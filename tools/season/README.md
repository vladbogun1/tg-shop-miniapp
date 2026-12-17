# Новый год 2027 (год Козы): сезонная надстройка

Оформление поверх обычного сайта и Mini App. Обычный код не меняется: вся тема висит на `html[data-event="newyear"]`.
Атрибут ставит маленький скрипт в `<head>`, и только в окне **20.12.2026 00:00 – 14.01.2027 24:00 по Киеву**.
После окна сайт сам становится обычным, но код и картинки нужно убрать отдельным коммитом (см. ниже).

Статус: `active` до 14.01.2027.

## Что входит

| Что | Где |
|---|---|
| Окно дат, принудительный режим, head-скрипт | `packages/core/src/season.ts` (+ `season.test.ts`) |
| Список перерисованных картинок (генерируется) | `packages/core/src/season-assets.ts` ← `node tools/season/ny-manifest.mjs` |
| Подмена `/mascot/*`, `/case/*` на `-ny` под тем же URL | `site/middleware.ts` (`seasonalAsset`), `frontend/middleware.ts` |
| Тема: палитра, фон с сиянием и горами, сугробы на кнопке/баннере/плитках, ледяные осколки, иней, гирлянда, сугроб, прелоадер | `packages/ui/src/season/newyear.css` |
| Места для осколков и сугроба вокруг первого экрана | `.ny-deco` в `site/app/[locale]/page.tsx` (без сезона скрыты) |
| Снег (canvas) | `packages/ui/src/season/Snow.tsx`; сайт — `site/components/scene/SceneFx.tsx`, Mini App — `frontend/features/home/ui/SeasonSnow.tsx` (только на главной, портал в `.scene`: в общем layout не влезал в бюджет бандла) |
| Хук `useSeason()` | `packages/ui/src/season/use-season.ts` |
| Лента «З Новим роком Кози!» на баннере | `site/features/home/ui/HeroBanner.tsx` + `.hb-ny` в `hero-banner.css` |
| Приветствие вместо подписи на главной Mini App | `frontend/features/home/ui/HomeScreen.tsx` |
| Текст на 3 языках | сайт — ключ `season.ny.greeting` в `site/i18n/{uk,ru,en}.ts`; в Mini App приветствия нет: словарь входит во все её страницы, а кабинет уже на пределе бюджета бандла |
| Картинки | `site/public/mascot-ny/**`, `site/public/case-ny/**`, `frontend/public/case-ny/**`, `{site,frontend}/public/season/ny/*` |
| Как рисовали (ChatGPT, скилл gpt-image) | `tools/season/art/` — `style_bible.txt`, `case_bible.txt`, `specs.json`, `build.py gen|fit`, `sheet.py`, `decor.py` (сияние, осколки, сугроб из трёх частей) |

## Как посмотреть до 20.12 и выключить вручную

- В браузере: `?season=newyear` (запоминается в cookie `cs-season` на 30 дней), `?season=off`, `?season=auto` — снова по датам.
- На сервере: `SEASON_FORCE=newyear` или `off` в `.env` (сильнее cookie), затем пересоздать контейнеры сайта и Mini App.
  - Подмена картинок (middleware) слушается переменной сразу.
  - Mini App: его HTML статический, поэтому middleware кладёт `SEASON_FORCE` в cookie `cs-season` на сутки, а head-скрипт её читает.
  - Сайт: значение попадает в head-скрипт при рендере страницы (ISR). Главная подхватит за минуту, остальные страницы —
    когда перерендерятся. Чтобы аварийно выключить тему на сайте сразу: `SEASON_FORCE=off` + сброс кэша сайта
    (скилл shop-seo-check, `/_site/revalidate`). Иначе какое-то время возможна тема со старыми картинками.
- Время: head-скрипт смотрит на часы посетителя, подмена картинок — на часы сервера. С неверными часами на телефоне на
  границах окна возможна тема без коз или козы без темы; это допустимо.

## Как убрать после 14.01.2027

Одним коммитом:
1. Удалить `packages/core/src/season.ts`, `season-assets.ts`, `season.test.ts`, папку `packages/ui/src/season/`,
   экспорты `./season*` и `"sideEffects": ["*.css"]` → обратно `false` в `packages/ui/package.json`.
2. `site/middleware.ts`: убрать `seasonalAsset` и `"/mascot/:path*", "/case/:path*"` из matcher. Удалить `frontend/middleware.ts`.
3. Layout сайта и Mini App: убрать сезонный `<script>` и импорт `newyear.css` (и комментарий над `.scene` в Mini App).
4. `SceneFx.tsx` вернуть к одним искрам (`git log -p site/components/scene/SceneFx.tsx`), убрать ленту из HeroBanner,
   из HomeScreen — `<SeasonSnow />` и файл `SeasonSnow.tsx`; ключ `season.ny.greeting` из `site/i18n/*`.
   В `site/app/[locale]/page.tsx` убрать `ny-hero` и спаны `ny-deco` (обёртку вокруг `<HeroBanner />` можно оставить).
5. Удалить картинки `mascot-ny`, `case-ny`, `public/season/` в обоих приложениях. `tools/season/` можно оставить как
   образец на следующий год или перенести в тег (как `halloween-2026-final`).
6. `npm run lint && npm run typecheck && npm run test && npm run arch:front && npm run build`, `npm run check:bundle`.

## Что не перерисовано и почему

- `mascot/scenes/desk|magnetic|mousepad|sale` — на них нет персонажа, только предметы.
- `mascot/icons/*` — иконки устройств на баннере, без маскота; зимний вид даёт тема вокруг.
- `mascot/coin.png`, `spark.png` — мелкие частицы; `sweeper.png` — робот-пылесос, коза рядом с ним не нужна.
- Роботы (`scenes/cable|glass|glides|mechanical`, `trust/hauler_box`) не превращаются в козу: только колпак Санты (и подарок у погрузчика).
