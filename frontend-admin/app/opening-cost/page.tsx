import { redirect } from "next/navigation";

/** «Начальная себестоимость» стала видом «Поставок»: старые остатки без закупки. */
export default function OpeningCostPage() {
  redirect("/supplies?view=opening");
}
