/** Куда ведут ссылки прежнего раздела «Поставки»: вкладки и «создать с товаром» стали видами и экранами нового. */
const TABS: Record<string, string> = { drafts: "/supplies?task=WAITING", demand: "/supplies?view=demand" };

export function formerSuppliesHref(params: Record<string, string | string[] | undefined>): string {
  const one = (name: string) => {
    const v = params[name];
    return (Array.isArray(v) ? v[0] : v) ?? "";
  };
  const product = one("newProduct");
  if (product) return `/supplies/new?product=${encodeURIComponent(product)}`;
  return Object.hasOwn(TABS, one("tab")) ? TABS[one("tab")] : "/supplies";
}
