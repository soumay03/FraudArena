package com.fraudarena.simulation;

import com.fraudarena.account.AccountService;
import com.fraudarena.fraud.FraudProperties;
import com.fraudarena.fraud.RiskPolicy;
import com.fraudarena.security.Caller;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static com.fraudarena.simulation.SimulationSettings.*;
import static com.fraudarena.simulation.SimulationSettings.Status.*;

@Slf4j
@Service
@RequiredArgsConstructor
class SimulationService {

    private static final BigDecimal BOT_BALANCE = new BigDecimal("100000.00");
    private static final BigDecimal WALLET_BALANCE = new BigDecimal("1000000.00");
    private static final BigDecimal CARD_TEST_BALANCE = new BigDecimal("2.00");
    private static final EnumSet<Profile> ALWAYS_ACTIVE_PROFILES = EnumSet.of(Profile.HIGH_VALUE,
            Profile.REGULAR_SHOPPER, Profile.HIGH_INCOME, Profile.BUSINESS);

    private final SimulationRepository simulations;
    private final SimulationLedger ledger;
    private final AccountService accounts;
    private final FraudProperties properties;
    private final SimulationWorker worker;

    @Transactional
    public Session create(Create config, Caller caller) {
        boolean defaultBots = config.population() == null;
        var population = defaultBots ? defaultPopulation(config.difficulty()) : config.population();
        validatePopulation(population);
        return create(config, population, caller.name(), null, properties.defaultPolicy(), defaultBots,
                ThreadLocalRandom.current().nextLong());
    }

    @Transactional
    public Session command(UUID id, Command command, Caller caller) {
        boolean speedCommand = command.action() == Action.SET_SPEED;
        if (speedCommand != (command.ticksPerSecond() != null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Supply ticksPerSecond only with SET_SPEED.");
        }
        var simulation = lockOwned(id, caller);
        if (command.action() == Action.RESET) {
            if (simulation.getStatus() != STOPPED && simulation.getStatus() != COMPLETED) {
                throw Simulation.conflict("Stop the simulation before resetting it.");
            }
            var population = ledger.bots(id).stream()
                    .map(bot -> new Population(bot.profile(), 1, bot.frequency(), bot.intensity(), bot.difficulty(), bot.enabled()))
                    .toList();
            var config = new Create(simulation.getName(), simulation.getDifficulty(),
                    simulation.getTicksPerSecond(), simulation.getMaxTicks(), population);
            return create(config, population, simulation.getOwnerPrincipal(), id, simulation.policy(properties.defaultPolicy()),
                    simulation.isDefaultBots(), simulation.getRandomKey());
        }
        simulation.command(command, Instant.now());
        if (command.action() == Action.STEP) {
            worker.applyTick(simulation);
        }
        log.atInfo().addKeyValue("simulationId", id).addKeyValue("action", command.action())
                .addKeyValue("status", simulation.getStatus()).addKeyValue("actor", caller.name())
                .log("Simulation command applied");
        return simulation.response();
    }

    @Transactional(readOnly = true)
    public Session get(UUID id, Caller caller) {
        return simulations.findById(id)
                .filter(row -> caller.admin() || caller.reviewer() || caller.name().equals(row.getOwnerPrincipal()))
                .orElseThrow(SimulationService::notFound).response();
    }

    @Transactional
    public void delete(UUID id, Caller caller) {
        var simulation = lockOwned(id, caller);
        ledger.deleteSessionData(id);
        simulations.delete(simulation);
    }

    @Transactional(readOnly = true)
    public void requireReportAccess(UUID id, Caller caller) {
        simulations.findById(id).filter(row -> caller.admin() || caller.name().equals(row.getOwnerPrincipal()))
                .orElseThrow(SimulationService::notFound);
    }

    @Transactional(readOnly = true)
    public Page<Session> history(Status status, int page, int size, Caller caller) {
        var pagination = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        return simulations.history(caller.name(), caller.admin() || caller.reviewer(), status, pagination)
                .map(Simulation::response);
    }

    @Transactional(readOnly = true)
    public Settings settings(UUID id, Caller caller) {
        var simulation = simulations.findById(id)
                .filter(row -> caller.admin() || caller.name().equals(row.getOwnerPrincipal()))
                .orElseThrow(SimulationService::notFound);
        var defaults = properties.defaultPolicy();
        var bots = ledger.bots(id);
        var botDefaults = bots.stream().collect(Collectors.toMap(Bot::slot,
                bot -> defaultBotSettings(bot.profile(), simulation.getDifficulty(), simulation.isDefaultBots())));
        return new Settings(simulation.policy(defaults), defaults, bots, botDefaults);
    }

    @Transactional
    public void changePolicy(UUID id, RiskPolicy policy, Caller caller) {
        var simulation = lockOwned(id, caller);
        simulation.requireEditable();
        if (!properties.defaultPolicy().weights().keySet().equals(policy.weights().keySet())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Supply a weight for each known rule.");
        }
        simulation.setPolicy(policy);
    }

    @Transactional
    public void changeBot(UUID id, int slot, BotUpdate update, Caller caller) {
        lockOwned(id, caller).requireEditable();
        updateBot(id, slot, update);
    }

    @Transactional
    public void changeBots(UUID id, BotChanges changes, Caller caller) {
        lockOwned(id, caller).requireEditable();
        var slots = new HashSet<Integer>();
        for (var bot : changes.bots()) {
            if (!slots.add(bot.slot())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Supply each bot slot only once.");
            }
            updateBot(id, bot.slot(), bot.settings());
        }
    }

    private void updateBot(UUID id, int slot, BotUpdate update) {
        if (!ledger.updateBot(id, slot, update)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bot slot was not found.");
        }
    }

    record Settings(RiskPolicy policy, RiskPolicy defaults, List<Bot> bots, Map<Integer, BotUpdate> botDefaults) {}

    private Simulation lockOwned(UUID id, Caller caller) {
        return simulations.findByIdForUpdate(id)
                .filter(row -> caller.admin() || caller.name().equals(row.getOwnerPrincipal()))
                .orElseThrow(SimulationService::notFound);
    }

    private Session create(Create config, List<Population> population, String owner, UUID resetFrom, RiskPolicy policy,
                           boolean defaultBots, long randomKey) {
        var simulation = new Simulation(config, owner, resetFrom, Instant.now(), defaultBots, randomKey);
        simulation.setPolicy(policy);
        simulation = simulations.saveAndFlush(simulation);
        var id = simulation.getId();
        for (var wallet : BotStrategy.Wallet.values()) {
            long account = accounts.createSimulationAccount(id, "Fictional wallet " + (wallet.ordinal() + 1),
                    WALLET_BALANCE, EPOCH.minus(2, ChronoUnit.DAYS));
            ledger.addWallet(id, wallet.ordinal(), account);
        }
        int slot = 0;
        for (var group : population) {
            var profile = group.profile();
            int frequency = group.frequency() == null ? profile.defaultFrequency : group.frequency();
            int intensity = group.intensity() == null ? DEFAULT_INTENSITY : group.intensity();
            var difficulty = group.difficulty() == null ? config.difficulty() : group.difficulty();
            for (int index = 0; index < group.count(); index++) {
                var balance = profile == Profile.CARD_TESTING ? CARD_TEST_BALANCE : BOT_BALANCE;
                var age = switch (profile) {
                    case DORMANT -> 45;
                    case NEW_CUSTOMER -> 1;
                    case HIGH_VALUE -> 3;
                    default -> 10;
                };
                long account = accounts.createSimulationAccount(id, "Fictional user " + (slot + 1),
                        balance, EPOCH.minus(age, ChronoUnit.DAYS));
                ledger.addBot(id, new Bot(slot, profile, account, frequency, intensity, difficulty, !Boolean.FALSE.equals(group.enabled())));
                slot++;
            }
        }
        return simulation.response();
    }

    private void validatePopulation(List<Population> population) {
        int total = 0;
        var unique = EnumSet.noneOf(Profile.class);
        for (var group : population) {
            total += group.count();
            if (!unique.add(group.profile())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Each profile must appear once.");
            }
        }
        if (total > MAX_BOTS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A session supports up to " + MAX_BOTS + " bots.");
        }
    }

    private static List<Population> defaultPopulation(Difficulty difficulty) {
        return Arrays.stream(Profile.values()).map(profile -> {
            var settings = defaultBotSettings(profile, difficulty, true);
            return new Population(profile, 1, settings.frequency(), settings.intensity(), settings.difficulty(), settings.enabled());
        }).toList();
    }

    private static BotUpdate defaultBotSettings(Profile profile, Difficulty difficulty, boolean defaultBots) {
        boolean activeByDefault = ALWAYS_ACTIVE_PROFILES.contains(profile) || switch (profile) {
            case ACCOUNT_TAKEOVER -> difficulty != Difficulty.EASY;
            case STRUCTURING, COORDINATED -> difficulty == Difficulty.HARD;
            default -> false;
        };
        return new BotUpdate(!defaultBots || activeByDefault,
                defaultBots && activeByDefault ? 100 : profile.defaultFrequency, DEFAULT_INTENSITY, difficulty);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulation was not found.");
    }
}
