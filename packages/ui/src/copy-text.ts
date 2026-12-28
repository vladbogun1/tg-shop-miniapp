/**
 * Копирование в буфер — одно на все приложения. Вызывать прямо из обработчика нажатия: без жеста браузер откажет.
 *
 * Во встроенных браузерах (Telegram, TikTok, старые WebView) `navigator.clipboard` бывает недоступен или отвечает
 * отказом — тогда скрытое поле и `execCommand("copy")`. `false` — не вышло ни так, ни так: вызывающий обязан
 * сказать об этом человеку, а не молчать.
 */
export async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard?.writeText) {
      await navigator.clipboard.writeText(text);
      return true;
    }
  } catch {
    /* отказ — пробуем старый способ */
  }
  return legacyCopy(text);
}

function legacyCopy(text: string): boolean {
  const focused = document.activeElement;
  const ta = document.createElement("textarea");
  ta.value = text;
  ta.setAttribute("readonly", "");
  ta.style.position = "fixed";
  ta.style.top = "0";
  ta.style.opacity = "0";
  // Меньше 16px — iOS приближает страницу при фокусе.
  ta.style.fontSize = "16px";
  document.body.appendChild(ta);
  try {
    ta.focus({ preventScroll: true });
    ta.setSelectionRange(0, text.length);
    return document.execCommand("copy");
  } catch {
    return false;
  } finally {
    ta.remove();
    if (focused instanceof HTMLElement) focused.focus({ preventScroll: true });
  }
}
