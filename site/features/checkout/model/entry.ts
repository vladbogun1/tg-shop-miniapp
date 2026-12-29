/**
 * The ways into the checkout form of a visitor who has not signed in. Their choice is kept in the address: Back returns
 * to the choice, a reload keeps the form.
 */
const GUEST_PARAM = "guest";

export const GUEST_FORM_PATH = `/checkout?${GUEST_PARAM}=1`;

export function choseGuestForm(params: { get(name: string): string | null }): boolean {
  return params.get(GUEST_PARAM) === "1";
}

/** To the sign-in page and back to the checkout. */
export function checkoutLoginPath(href: (path: string) => string): string {
  return href(`/login?next=${encodeURIComponent(href("/checkout"))}`);
}
