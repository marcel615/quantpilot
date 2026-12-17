import { gap, percent, weight } from './format';
import type { Proposal, Reanalysis, Recommended } from './historyApi';

export const PROFILE_LABELS: Record<string, string> = {
  RETURN: '수익 추구형',
  BALANCED: '균형형',
  STABILITY: '안정 추구형',
};

export const STATUS_LABELS = {
  PENDING: '결정 대기',
  APPROVED: '승인함',
  REJECTED: '거절함',
} as const;

const EMPTY_TEXT = {
  NO_MATCH:
    '조건을 만족하는 추천 자산이 없어 목표 비중을 바꿀 근거가 없습니다. 현재 목표 비중을 유지합니다.',
  INSUFFICIENT_DATA:
    '분석할 가격 데이터가 부족해 추천을 만들지 못했습니다. 기간을 바꿔 다시 시도할 수 있습니다.',
} as const;

// A saved reanalysis as it was shown: today's targets against what the recommendation would add, with the evidence.
// `onDecide` is given only while the analysis waits for the person's decision.
export function ReanalysisView({
  reanalysis,
  busy,
  onDecide,
}: {
  reanalysis: Reanalysis;
  busy?: boolean;
  onDecide?: (decision: { decision: 'APPROVE'; profile: string } | { decision: 'REJECT' }) => void;
}) {
  const { result } = reanalysis;
  const { recommendation } = result;
  return (
    <section className="risk-analysis" aria-label="재분석 결과">
      <h3>재분석 결과</h3>
      <p>
        분석 기간 {reanalysis.periodStart} ~ {reanalysis.periodEnd} · 비교한 투자 계획 이력{' '}
        {reanalysis.baseRevision}번 · {STATUS_LABELS[reanalysis.status]}
        {reanalysis.chosenProfile && ` (${PROFILE_LABELS[reanalysis.chosenProfile]})`}
      </p>
      <h4>현재 목표 비중</h4>
      <p>
        {result.current
          .map((item) => `${item.symbol} ${weight.format(item.proposedPercent)}%`)
          .join(', ')}
      </p>
      {recommendation.status !== 'OK' ? (
        <p role="status">{EMPTY_TEXT[recommendation.status]}</p>
      ) : (
        <>
          <p className="market-note">
            선정 구간 {recommendation.selectionPeriod.startDate} ~{' '}
            {recommendation.selectionPeriod.endDate}, 검증 구간{' '}
            {recommendation.validationPeriod.startDate} ~ {recommendation.validationPeriod.endDate}
            의 가격으로 계산했습니다. 현재 목표 비중의 누적 수익률은 선정 구간{' '}
            {percent.format(recommendation.selectionBase.metrics.cumulativeReturn)}, 최대 낙폭{' '}
            {percent.format(recommendation.selectionBase.metrics.maxDrawdown.value)}입니다.
          </p>
          <div className="table-scroll" tabIndex={0}>
            <table aria-label="추천안별 목표 비중 비교">
              <thead>
                <tr>
                  <th scope="col">유형</th>
                  <th scope="col">추가 자산</th>
                  <th scope="col">제안 목표 비중</th>
                  <th scope="col">선정 구간 수익률 차이</th>
                  <th scope="col">최대 낙폭 차이</th>
                  <th scope="col">검증 구간 수익률 차이</th>
                </tr>
              </thead>
              <tbody>
                {result.proposals.map((proposal) => (
                  <ProposalRow
                    key={proposal.profile}
                    proposal={proposal}
                    recommended={recommendation.recommendations.find(
                      (item) => item.profile === proposal.profile,
                    )}
                  />
                ))}
              </tbody>
            </table>
          </div>
          {onDecide && (
            <Decision proposals={result.proposals} busy={busy === true} onDecide={onDecide} />
          )}
        </>
      )}
      {onDecide && recommendation.status !== 'OK' && (
        <div className="actions">
          <button type="button" disabled={busy} onClick={() => onDecide({ decision: 'REJECT' })}>
            확인했습니다 (목표 비중 유지)
          </button>
        </div>
      )}
      <p className="market-note" role="note">
        과거 데이터로 계산한 참고 자료이며 앞으로의 수익을 보장하지 않습니다. 승인하기 전에는 목표
        비중이 바뀌지 않고 매매는 자동으로 이루어지지 않습니다.
      </p>
    </section>
  );
}

function ProposalRow({
  proposal,
  recommended,
}: {
  proposal: Proposal;
  recommended: Recommended | undefined;
}) {
  const label = PROFILE_LABELS[proposal.profile];
  return (
    <tr>
      <th scope="row">{label}</th>
      <td>
        {proposal.symbol} {proposal.weightPercent}%
      </td>
      <td>
        {proposal.applicable ? (
          proposal.weights
            .map((item) => `${item.symbol} ${weight.format(item.proposedPercent)}%`)
            .join(', ')
        ) : (
          <span>적용할 수 없음: {proposal.unavailableReason}</span>
        )}
      </td>
      <td>{recommended ? gap(recommended.selection.versusBase.cumulativeReturnPoints) : '-'}</td>
      <td>{recommended ? gap(recommended.selection.versusBase.maxDrawdownPoints) : '-'}</td>
      <td>
        {recommended?.validation
          ? gap(recommended.validation.versusBase.cumulativeReturnPoints)
          : '검증 구간 데이터 없음'}
      </td>
    </tr>
  );
}

function Decision({
  proposals,
  busy,
  onDecide,
}: {
  proposals: Proposal[];
  busy: boolean;
  onDecide: (decision: { decision: 'APPROVE'; profile: string } | { decision: 'REJECT' }) => void;
}) {
  return (
    <div className="actions" role="group" aria-label="재분석 결정">
      {proposals.map((proposal) => (
        <button
          key={proposal.profile}
          type="button"
          disabled={busy || !proposal.applicable}
          onClick={() => onDecide({ decision: 'APPROVE', profile: proposal.profile })}
        >
          {PROFILE_LABELS[proposal.profile]} 추천으로 목표 변경
        </button>
      ))}
      <button
        type="button"
        className="secondary-button"
        disabled={busy}
        onClick={() => onDecide({ decision: 'REJECT' })}
      >
        변경하지 않고 유지
      </button>
    </div>
  );
}
