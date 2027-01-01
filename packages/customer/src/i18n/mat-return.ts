/**
 * Предупреждение о возврате ковриков (returns.md) на всех языках. Не в общем словаре: тот грузится на каждом маршруте
 * (бюджет бандла), а эти фразы нужны только карточке коврика; на сайте их читает серверный компонент.
 */
import { matReturnEn } from "./mat-return-en";
import { matReturnRu, type MatReturnKey } from "./mat-return-ru";
import { matReturnUk } from "./mat-return-uk";
import type { ScopedTexts } from "./scoped-texts";

export const MAT_RETURN_TEXTS: ScopedTexts<MatReturnKey> = { ru: matReturnRu, uk: matReturnUk, en: matReturnEn };
