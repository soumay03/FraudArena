import { PanelHeader } from '@/components/dashboard'
import { Card } from '@/components/ui/card'
import { count, money, percent, type Metrics } from '@/simulation'

function diagnosticValues(m: Metrics) {
  return {
    precision: ['Precision', percent(m.precision)],
    recall: ['Recall', percent(m.recall)],
    f1: ['F1 score', percent(m.f1Score)],
    accuracy: ['Detection accuracy', percent(m.detectionAccuracy)],
    falsePositiveRate: ['False positive rate', percent(m.falsePositiveRate)],
    latency: ['Average decision latency', m.averageDecisionLatencyMs === null ? '—' : m.averageDecisionLatencyMs.toFixed(2) + ' ms'],
    balancedScore: ['Balanced score', m.balancedScore === null ? '—' : m.balancedScore.toFixed(1) + ' / 100'],
  }
}

function EvaluationFacts({ values }: { values: string[][] }) {
  return <dl className="facts-grid evaluation-grid">{values.map(([label, value]) =>
    <div key={label}><dt>{label}</dt><dd>{value}</dd></div>
  )}</dl>
}

export function Evaluation({ metrics: m }: { metrics: Metrics }) {
  const stats = diagnosticValues(m)
  const values = [
    ['True positives', count(m.truePositives)], ['True negatives', count(m.trueNegatives)],
    ['False positives', count(m.falsePositives)], ['False negatives', count(m.falseNegatives)],
    stats.precision, stats.recall, stats.f1, stats.accuracy, stats.falsePositiveRate,
    ['Fraud loss', money(m.fraudLossAmount)], ['Prevented fraud', money(m.preventedFraudAmount)],
    stats.latency, stats.balancedScore, ['Pending challenges', count(m.pendingChallenges)],
  ]
  return <Card className="evaluation-panel"><PanelHeader title="Performance evaluation" description={count(m.attempts - m.pendingChallenges) + ' final fraud decisions · ' + count(m.latencySamples) + ' measured decisions'} />
    <EvaluationFacts values={values} />
    <p className="panel-note">Pending challenges enter the score after resolution. The balanced score gives fraud recall and legitimate acceptance equal weight. A dash means the metric has insufficient data.</p>
  </Card>
}

function PaymentOutcomes({ title, blocked, allowed }: { title: string; blocked: number; allowed: number }) {
  const total = blocked + allowed
  const ring = total ? `conic-gradient(var(--decision-block) ${blocked / total * 100}%, var(--decision-allow) 0)` : undefined
  return <section className="evaluation-block payment-outcomes" aria-label={title}>
    <h3>{title}</h3>
    <dl className="payment-counts">
      <div><dt><i className="legend-dot outcome-blocked" />Blocked</dt><dd>{count(blocked)}</dd></div>
      <div><dt><i className="legend-dot outcome-allowed" />Allowed</dt><dd>{count(allowed)}</dd></div>
    </dl>
    <div className="payment-ring" style={{ background: ring }} role="img"
      aria-label={title + ': ' + count(blocked) + ' blocked, ' + count(allowed) + ' allowed'}>
      <div><strong>{count(total)}</strong><span>Final decisions</span></div>
    </div>
  </section>
}

function MoneyImpact({ saved, lost }: { saved: number; lost: number }) {
  const total = saved + lost
  return <section className="evaluation-block money-impact" aria-label="Fraud financial impact">
    <dl className="evaluation-comparison">
      <div><dt><i className="legend-dot money-saved" />Money saved</dt><dd>{money(saved)}</dd></div>
      <div><dt><i className="legend-dot money-lost" />Money lost</dt><dd>{money(lost)}</dd></div>
    </dl>
    <div className="impact-bar" role="img" aria-label={money(saved) + ' saved and ' + money(lost) + ' lost'}>
      {total > 0 && <>
        <span className="money-saved" style={{ width: saved / total * 100 + '%' }} />
        <span className="money-lost" style={{ width: lost / total * 100 + '%' }} />
      </>}
    </div>
  </section>
}

function PredictionResults({ right, wrong }: { right: number; wrong: number }) {
  const total = right + wrong
  return <section className="evaluation-block prediction-results" aria-label="Engine predictions">
    <div className="prediction-heading"><h3>Engine predictions</h3><p>Final decisions compared with known payment labels</p></div>
    <div className="evaluation-comparison">
      {[{ label: 'Right predictions', value: right, tone: 'outcome-allowed' }, { label: 'Wrong predictions', value: wrong, tone: 'outcome-blocked' }].map(result =>
        <div key={result.label}>
          <span>{result.label}</span>
          <strong>{count(result.value)}</strong>
          <div className="prediction-bar" role="img" aria-label={result.label + ': ' + count(result.value) + ' of ' + count(total)}>
            <span className={result.tone} style={{ width: (total ? result.value / total * 100 : 0) + '%' }} />
          </div>
        </div>
      )}
    </div>
  </section>
}

export function ArenaEvaluation({ metrics: m }: { metrics: Metrics }) {
  const finalized = m.truePositives + m.trueNegatives + m.falsePositives + m.falseNegatives
  return <Card className="evaluation-panel arena-evaluation">
    <PanelHeader title="Performance evaluation" description={count(finalized) + ' final fraud decisions · ' + count(m.latencySamples) + ' measured decisions'} />
    <div className="arena-evaluation-body">
      <div className="payment-outcome-grid">
        <PaymentOutcomes title="Fraud payments" blocked={m.truePositives} allowed={m.falseNegatives} />
        <PaymentOutcomes title="Genuine payments" blocked={m.falsePositives} allowed={m.trueNegatives} />
        <aside className="evaluation-block pending-challenges">
          <dl><dt>Pending challenges</dt><dd>{count(m.pendingChallenges)}</dd></dl>
          <p>Challenges count toward final results after resolution.</p>
        </aside>
      </div>
      <MoneyImpact saved={m.preventedFraudAmount} lost={m.fraudLossAmount} />
      <PredictionResults right={m.truePositives + m.trueNegatives} wrong={m.falsePositives + m.falseNegatives} />
      <details className="evaluation-details">
        <summary>Detailed metrics</summary>
        <EvaluationFacts values={Object.values(diagnosticValues(m))} />
        <p className="panel-note">The balanced score gives fraud recall and genuine acceptance equal weight. A dash means the metric has insufficient data.</p>
      </details>
    </div>
  </Card>
}
