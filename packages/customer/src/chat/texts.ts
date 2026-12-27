import type { ChatTextTexts } from "@shop/ui/chat";
import type { LooseT } from "@shop/core/i18n";

/** Тексты `ChatText` на языке покупателя. */
export function chatTexts(t: LooseT): ChatTextTexts {
  return {
    copy: (label) => t("common.copy", { label }),
    copied: t("common.copied"),
    copyFailed: t("common.copyFailed"),
    track: t("parcel.track"),
    kind: {
      iban: t("chat.kind.iban"),
      card: t("chat.kind.card"),
      ttn: t("chat.kind.ttn"),
      taxId: t("chat.kind.taxId"),
      phone: t("chat.kind.phone"),
      recipient: t("chat.kind.recipient"),
      purpose: t("chat.kind.purpose"),
      promo: t("chat.kind.promo"),
      code: t("chat.kind.code"),
    },
  };
}
