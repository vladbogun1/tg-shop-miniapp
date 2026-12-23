interface Flags {
  isLoading: boolean;
  isError: boolean;
  data?: unknown;
}

/** Loading / failed / nothing-to-show flags of the reviews screen, from its three queries. */
export function reviewsScreenState(input: {
  hasToken: boolean;
  queries: [Flags, Flags, Flags];
  showPending: boolean;
  mineCount: number;
  bonusCount: number;
}) {
  const loading = !input.hasToken || input.queries.some((q) => q.isLoading);
  // A failed background refetch keeps the old data on screen: there may be an unsent review in it.
  const failed = input.queries.some((q) => q.isError && q.data === undefined);
  const nothing = !loading && !failed && !input.showPending && input.mineCount === 0 && input.bonusCount === 0;
  return { loading, failed, nothing };
}
