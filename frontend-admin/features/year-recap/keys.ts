/** Ключи кэша фичи «Итоги года». */
export const yearRecapKeys = {
  status: (year: number) => ["year-recap", year, "status"] as const,
  page: (year: number) => ["year-recap", year, "page"] as const,
};
