import { toast } from "@shop/ui/toast";

const SIZE = 1200;
const failed = () => void toast.error("Не удалось сохранить картинку");

/** QR-код со страницы → PNG 1200×1200 (хватает для печати). */
export function downloadQr(svg: SVGElement | null | undefined, code: string): void {
  if (!svg) {
    failed();
    return;
  }
  const copy = svg.cloneNode(true) as SVGElement;
  copy.setAttribute("xmlns", "http://www.w3.org/2000/svg");
  copy.setAttribute("width", String(SIZE));
  copy.setAttribute("height", String(SIZE));
  const img = new Image();
  img.onerror = failed;
  img.onload = () => {
    const canvas = document.createElement("canvas");
    canvas.width = canvas.height = SIZE;
    const ctx = canvas.getContext("2d");
    if (!ctx) {
      failed();
      return;
    }
    ctx.drawImage(img, 0, 0, SIZE, SIZE);
    const a = document.createElement("a");
    a.href = canvas.toDataURL("image/png");
    a.download = `qr-${code}.png`;
    a.click();
  };
  img.src = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(copy.outerHTML)}`;
}
