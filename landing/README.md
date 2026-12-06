# OptiBuy — лендинг

Статический одностраничный сайт (`index.html`, `styles.css`, `script.js`), без сборки и внешнего JS. Шрифты — Google Fonts (Onest, Unbounded).
Локальный просмотр: `npx serve landing`. Деплой: Vercel, корень проекта — папка `landing`.

## Демо-ссылка
`https://optibuy-frontend.onrender.com` стоит ровно в трёх местах `index.html`: hero, после блока «Как работает», финальный блок.

## Медиа (`landing/media/`)
Ноутбук (1440×900): `desktop-flow.{mp4,webm,jpg}`, `desktop-{home,catalog,compare,request,supplier}.jpg`.
Смартфон (780×1688): `mobile-flow.{mp4,webm,jpg}`, `mobile-{home,catalog,compare,request}.jpg`.
Видео подгружаются скриптом только для подходящего экрана (≥ 900 px — ноутбук, меньше — смартфон), ставятся на паузу вне экрана и при `prefers-reduced-motion` (остаётся постер). Пока файла нет, рамка показывает фирменный градиент.

## Исследование
Все цифры блока «Исследование» и полосы под hero — в одном месте: `<script type="application/json" id="research-data">` в `index.html`. Сейчас это **демо-данные** (плашки «демо-данные»). Для реальных результатов измените JSON и уберите `"demo": true` (плашки скроются). В HTML остались те же числа как запасной вариант без JS — при замене поправьте и их (`data-stat`).

## Контакт
Найдите `<!-- TODO: contact -->` в `index.html`, подставьте адрес в `href` ссылки `data-contact` внутри `#contact`. `script.js` скопирует его в остальные ссылки `data-contact` (FAQ, финальный блок) и покажет их, когда `href` перестанет быть `#`.

## Прочее
`assets/home-wide.webp` используется только как `og:image`; `home-mobile.webp` больше не нужен.
