/** Site paths of an order page, without the locale prefix: a signed-in customer's and a guest's (no account). */
export const orderPath = (id: string) => `/account/orders/${id}`;
/** Adding an order placed without signing in: a path of its own, because the sign-in drops the query. */
export const addGuestOrderPath = "/account/orders/add";
export const guestOrderPath = (id: string) => `/o/${id}`;
