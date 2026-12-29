/** Тексты «добавить заказ, оформленный без входа» — English. */
import type { guestClaimRu } from "./guest-claim-ru";

export const guestClaimEn: Record<keyof typeof guestClaimRu, string> = {
  "claim.title": "Add an order placed without signing in",
  "claim.text": "Enter the e-mail you gave with the order. We will send a code to it — no phone or order number needed.",
  "claim.email": "E-mail from the order",
  "claim.emailError": "Enter an e-mail, for example name@gmail.com",
  "claim.suggest": "Did you mean {email}? Fix it",
  "claim.send": "Send the code",
  "claim.codeText": "If there is an order with {email}, we have sent a code to it. It works for 10 minutes. No letter? Check Spam and whether this is the e-mail you gave.",
  "claim.code": "Code from the e-mail, 6 digits",
  "claim.open": "Show my orders",
  "claim.again": "Send the code again",
  "claim.resent": "If there is an order, a new code is on its way",
  "claim.otherEmail": "Another e-mail",
  "claim.chooseText": "Choose the orders. They will appear in your account, and their updates will come to Telegram instead of e-mail.",
  "claim.account": "Adding to the account: {name}",
  "claim.unpaid": "Pay first, using the link from the e-mail",
  "claim.none": "There are no more orders to add. The ones already added are in “My orders”.",
  "claim.add": "Add to my account",
  "claim.added": "The order has been added to your account",
  "claim.failed": "That did not work. Please try again.",
};
