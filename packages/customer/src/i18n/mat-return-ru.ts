/** Возврат ковриков в одноразовой упаковке — Russian: набор ключей задаёт этот файл. */
export const matReturnRu = {
  "matReturn.title": "Прежде чем вскрывать упаковку",
  "matReturn.text": "Если коврик запаян в одноразовый пакет (зип, отрывная полоса, плёнка), после вскрытия он не подлежит возврату и обмену, если просто не подошёл. На брак это не распространяется.",
  "matReturn.promise": "Не подошло — вернём деньги, если одноразовая упаковка не вскрыта.",
};

export type MatReturnKey = keyof typeof matReturnRu;
export type MatReturnDictionary = Record<MatReturnKey, string>;
