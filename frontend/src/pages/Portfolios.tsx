import PortfolioList from '../features/personal/PortfolioList';
import PortfolioForm from '../features/personal/PortfolioForm';
import PortfolioHistoryScreen from '../features/personal/PortfolioHistory';
import ReanalysisScreen from '../features/personal/Reanalysis';
import PortfolioManagementScreen from '../features/personal/PortfolioManagement';
import { CHOOSABLE_REASONS, type ChoosableReason } from '../features/personal/historyApi';
import { planPrefill } from '../features/personal/portfolioModel';

// The part of the address after `?`, which a screen of this section reads itself (`id`, or a plan to prefill).
function hashQuery() {
  return window.location.hash.split('?', 2)[1] ?? '';
}

export function Portfolios() {
  return <PortfolioList />;
}

export function InvestmentPlan() {
  const query = hashQuery();
  const id = new URLSearchParams(query).get('id');
  // A new address opens a new form, so a handed-over recommendation never lands in a form already being edited.
  return <PortfolioForm key={query} kind="PLAN" id={id} prefill={id ? null : planPrefill(query)} />;
}

// `reason` hands over why the holdings change, e.g. from the rebalancing screen.
function reasonOf(query: string): ChoosableReason | undefined {
  const value = new URLSearchParams(query).get('reason');
  return CHOOSABLE_REASONS.find((item) => item === value);
}

export function Holdings() {
  const query = hashQuery();
  return (
    <PortfolioForm
      key={query}
      kind="ACTUAL"
      id={new URLSearchParams(query).get('id')}
      prefill={null}
      reason={reasonOf(query)}
    />
  );
}

export function PortfolioManagement() {
  return <PortfolioManagementScreen />;
}

export function PortfolioHistory() {
  return (
    <PortfolioHistoryScreen key={hashQuery()} id={new URLSearchParams(hashQuery()).get('id')} />
  );
}

export function Reanalysis() {
  return <ReanalysisScreen key={hashQuery()} id={new URLSearchParams(hashQuery()).get('id')} />;
}
