/** Site paths of an order page, without the locale prefix: a signed-in customer's and a guest's (no account). */
export const orderPath = (id: string) => `/account/orders/${id}`;
export const guestOrderPath = (id: string) => `/o/${id}`;
