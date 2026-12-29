/** «Начать заново»: что останется, что уйдёт и почему сейчас нельзя. */
import { plural } from "./format";
import type { SupplyView } from "./types";

export interface RestartText {
  pictured: boolean;
  /** почему пункт недоступен; null — можно */
  refused: string | null;
  message: string;
}

export function restartText(r: SupplyView["restart"]): RestartText {
  const pictured = r?.pictured ?? false;
  const refused = !pictured ? "Сначала добавьте скрины заказа" : !r?.said ? "Вы ещё ничего не меняли" : null;
  const typed = r?.typed ?? 0;
  const what = typed > 0 ? `все ответы, правки и ${typed} ${plural(typed, "вписанный товар", "вписанных товара", "вписанных товаров")}` : "все ответы и правки";
  return { pictured, refused, message: `Уберём ${what}. Скрины и прочитанное с них останутся. Прошлую версию можно будет вернуть.` };
}
