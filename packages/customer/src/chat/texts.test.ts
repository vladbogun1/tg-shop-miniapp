import { expect, it } from "vitest";
import { translate, type LooseT } from "@shop/core/i18n";
import { sharedEn } from "../i18n/shared-en";
import { sharedRu } from "../i18n/shared-ru";
import { sharedUk } from "../i18n/shared-uk";
import { chatTexts } from "./texts";

// `translate` на пропущенный ключ возвращает сам ключ, а LooseT его не проверяет: покупатель увидел бы «chat.track».
it.each([["uk", sharedUk], ["ru", sharedRu], ["en", sharedEn]] as const)("все тексты чата есть в общем словаре: %s", (locale, dict) => {
  const t: LooseT = (key, params) => translate(dict, locale, key, params);
  const texts = chatTexts(t);
  const all = [texts.copy("X"), texts.copied, texts.copyFailed, texts.track, ...Object.values(texts.kind)];
  for (const s of all) expect(s).not.toMatch(/^[a-z]+\.[a-zA-Z.]+$/);
});
