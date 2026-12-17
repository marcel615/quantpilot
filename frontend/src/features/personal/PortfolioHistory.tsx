import { useCallback, useState } from 'react';
import { Action, Card } from '../../shared/Panel';
import { useAuth } from '../auth/index';
import { FollowUpPanel } from './FollowUpPanel';
import { amount, weight, when } from './format';
import {
  loadHistory,
  loadReanalysis,
  REASONS,
  type Change,
  type HistoryPage,
  type Reanalysis,
  type ReanalysisEntry,
  type Revision,
} from './historyApi';
import { listPortfolios, type PortfolioItem, type PortfolioKind } from './portfolioApi';
import { PROFILE_LABELS, ReanalysisView, STATUS_LABELS } from './ReanalysisView';
import { RequireLogin } from './RequireLogin';
import { useResource } from './useResource';

const TITLE = '포트폴리오 변경 이력';

const itemText = (item: PortfolioItem | null | undefined, kind: PortfolioKind) => {
  if (!item) return '없음';
  return kind === 'PLAN'
    ? `${weight.format(item.targetWeightPercent ?? 0)}%`
    : `${amount.format(item.quantity ?? 0)}주 · 평균 ${amount.format(item.averagePrice ?? 0)}`;
};

function changeKind(change: Change) {
  if (!change.before) return '추가';
  if (!change.after) return '제외';
  return '변경';
}

export default function PortfolioHistory({ id }: { id: string | null }) {
  return <RequireLogin title={TITLE}>{id ? <Loaded id={id} /> : <Choose />}</RequireLogin>;
}

function Choose() {
  const { state, reload } = useResource(listPortfolios);
  if (state.status === 'loading') {
    return (
      <Card title={TITLE}>
        <p role="status">포트폴리오를 불러오는 중입니다.</p>
      </Card>
    );
  }
  if (state.status !== 'ready') {
    return (
      <Card title={TITLE}>
        <p role="alert">포트폴리오를 불러오지 못했습니다.</p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }
  return (
    <Card title={TITLE}>
      {state.data.portfolios.length === 0 ? (
        <p>저장된 포트폴리오가 없습니다.</p>
      ) : (
        <>
          <p>이력을 볼 포트폴리오를 고르세요.</p>
          <ul className="portfolio-list">
            {state.data.portfolios.map((portfolio) => (
              <li key={portfolio.id} className="portfolio-entry">
                <a className="action" href={`#/portfolios/history?id=${portfolio.id}`}>
                  {portfolio.name} ({portfolio.kind === 'PLAN' ? '투자 계획' : '실제 투자'})
                </a>
              </li>
            ))}
          </ul>
        </>
      )}
      <Action to="/portfolios">내 포트폴리오로 돌아가기</Action>
    </Card>
  );
}

function Loaded({ id }: { id: string }) {
  const first = useCallback((signal: AbortSignal) => loadHistory(id, null, signal), [id]);
  const { state, reload } = useResource(first);
  if (state.status === 'loading') {
    return (
      <Card title={TITLE}>
        <p role="status">변경 이력을 불러오는 중입니다.</p>
      </Card>
    );
  }
  if (state.status === 'rejected') {
    return (
      <Card title="포트폴리오를 찾을 수 없습니다">
        <p role="alert">{state.message}</p>
        <Action to="/portfolios">내 포트폴리오로 돌아가기</Action>
      </Card>
    );
  }
  if (state.status === 'failed') {
    return (
      <Card title={TITLE}>
        <p role="alert">변경 이력을 불러오지 못했습니다.</p>
        <button type="button" onClick={reload}>
          다시 시도
        </button>
      </Card>
    );
  }
  return <History page={state.data} />;
}

function History({ page }: { page: HistoryPage }) {
  const { signedOut } = useAuth();
  const { portfolio } = page;
  const [older, setOlder] = useState<Revision[]>([]);
  const [next, setNext] = useState(page.nextBefore ?? null);
  const [loading, setLoading] = useState(false);
  const [notice, setNotice] = useState('');
  const kind = portfolio.kind;

  async function more() {
    if (next === null) return;
    setLoading(true);
    setNotice('');
    try {
      const outcome = await loadHistory(portfolio.id, next, new AbortController().signal);
      if (outcome.status === 'ok') {
        setOlder((items) => [...items, ...outcome.data.revisions]);
        setNext(outcome.data.nextBefore ?? null);
      } else if (outcome.status === 'signedOut') signedOut();
      else
        setNotice(
          outcome.status === 'rejected' ? outcome.message : '이전 이력을 불러오지 못했습니다.',
        );
    } catch {
      setNotice('이전 이력을 불러오지 못했습니다.');
    } finally {
      setLoading(false);
    }
  }

  const revisions = [...page.revisions, ...older];
  return (
    <>
      <Card title={`${portfolio.name} · 현재 구성`}>
        <p>
          {kind === 'PLAN' ? '투자 계획' : '실제 투자'} ·{' '}
          {portfolio.items.map((item) => `${item.symbol} ${itemText(item, kind)}`).join(', ')}
        </p>
        <p className="market-note">
          아래 이력은 저장할 때마다 당시의 구성을 따로 보관한 것이라 현재 구성을 바꿔도 달라지지
          않습니다.
        </p>
        <div className="actions">
          <Action
            to={
              kind === 'PLAN'
                ? `/portfolios/plan?id=${portfolio.id}`
                : `/portfolios/holdings?id=${portfolio.id}`
            }
          >
            수정
          </Action>
          {kind === 'PLAN' && (
            <Action to={`/portfolios/reanalysis?id=${portfolio.id}`}>재분석</Action>
          )}
          <Action to="/portfolios">내 포트폴리오</Action>
        </div>
      </Card>
      <Card title="변경 이력">
        <ol className="portfolio-list" aria-label="변경 이력">
          {revisions.map((revision) => (
            <RevisionEntry
              key={revision.number}
              portfolioId={portfolio.id}
              kind={kind}
              revision={revision}
            />
          ))}
        </ol>
        {notice && (
          <p role="alert" className="field-error">
            {notice}
          </p>
        )}
        {next !== null && (
          <button type="button" disabled={loading} onClick={() => void more()}>
            {loading ? '불러오는 중…' : '이전 이력 더 보기'}
          </button>
        )}
      </Card>
      {kind === 'PLAN' && <Analyses entries={page.reanalyses} portfolioId={portfolio.id} />}
    </>
  );
}

function RevisionEntry({
  portfolioId,
  kind,
  revision,
}: {
  portfolioId: string;
  kind: PortfolioKind;
  revision: Revision;
}) {
  const reanalysis = revision.reanalysisId;
  return (
    <li className="portfolio-entry stacked">
      <strong>
        #{revision.number} · {REASONS[revision.reason]}
        {revision.current && ' (현재)'}
      </strong>
      <span className="market-note">{when(revision.createdAt)}</span>
      {revision.memo && <span>메모: {revision.memo}</span>}
      {revision.previousName && (
        <span>
          이름 변경: {revision.previousName} → {revision.name}
        </span>
      )}
      {revision.first ? (
        <span className="market-note">
          {revision.reason === 'BASELINE'
            ? '이력을 기록하기 전부터 있던 구성이라 이 시점의 구성만 남아 있습니다.'
            : '처음 저장한 구성입니다.'}
        </span>
      ) : revision.changes.length === 0 ? (
        <span>종목과 {kind === 'PLAN' ? '비중' : '수량'}은 그대로입니다.</span>
      ) : (
        <ul>
          {revision.changes.map((change) => (
            <li key={change.symbol}>
              {change.symbol} {changeKind(change)}: {itemText(change.before, kind)} →{' '}
              {itemText(change.after, kind)}
            </li>
          ))}
        </ul>
      )}
      <details>
        <summary>이 시점의 구성</summary>
        <p>{revision.items.map((item) => `${item.symbol} ${itemText(item, kind)}`).join(', ')}</p>
      </details>
      {reanalysis && (
        <SavedAnalysis portfolioId={portfolioId} id={reanalysis} label="당시 재분석 결과 보기" />
      )}
      {!revision.first && <FollowUpPanel portfolioId={portfolioId} revision={revision.number} />}
    </li>
  );
}

function Analyses({ entries, portfolioId }: { entries: ReanalysisEntry[]; portfolioId: string }) {
  return (
    <Card title="재분석 기록">
      {entries.length === 0 ? (
        <p>아직 결정을 마친 재분석이 없습니다.</p>
      ) : (
        <ul className="portfolio-list">
          {entries.map((entry) => (
            <li key={entry.id} className="portfolio-entry stacked">
              <strong>
                {STATUS_LABELS[entry.status]}
                {entry.chosenProfile && ` · ${PROFILE_LABELS[entry.chosenProfile]}`}
              </strong>
              <span className="market-note">
                {entry.periodStart} ~ {entry.periodEnd} 분석 ·{' '}
                {when(entry.decidedAt ?? entry.createdAt)}
              </span>
              <SavedAnalysis portfolioId={portfolioId} id={entry.id} label="당시 분석 결과 보기" />
            </li>
          ))}
        </ul>
      )}
    </Card>
  );
}

// The analysis exactly as it was saved when the decision was made, loaded when asked for.
function SavedAnalysis({
  portfolioId,
  id,
  label,
}: {
  portfolioId: string;
  id: string;
  label: string;
}) {
  const { signedOut } = useAuth();
  const [open, setOpen] = useState(false);
  const [loaded, setLoaded] = useState<Reanalysis | null>(null);
  const [notice, setNotice] = useState('');

  async function show() {
    setOpen(true);
    if (loaded) return;
    setNotice('');
    try {
      const outcome = await loadReanalysis(portfolioId, id, new AbortController().signal);
      if (outcome.status === 'ok') setLoaded(outcome.data);
      else if (outcome.status === 'signedOut') signedOut();
      else
        setNotice(
          outcome.status === 'rejected' ? outcome.message : '분석 결과를 불러오지 못했습니다.',
        );
    } catch {
      setNotice('분석 결과를 불러오지 못했습니다.');
    }
  }

  if (!open) {
    return (
      <button type="button" className="secondary-button" onClick={() => void show()}>
        {label}
      </button>
    );
  }
  if (notice) {
    return (
      <p role="alert" className="field-error">
        {notice}
      </p>
    );
  }
  if (!loaded) return <p role="status">분석 결과를 불러오는 중입니다.</p>;
  return <ReanalysisView reanalysis={loaded} />;
}
