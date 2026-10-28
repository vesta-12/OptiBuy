# Происхождение материалов и внешние справочники

## Материалы проекта

| Источник | Использование |
|---|---|
| `OptiBuy_Approved_Brand_Kit.zip` | Логотипы SVG/PNG, брендборд, утверждённые цвета; файлы скопированы без перерисовки. |
| `OptiBuy_UI_Selection.json` | Пользовательский выбор: все 25 компонентов C. Копия в `references/` без изменения. |
| `OptiBuy_UI_Lab_v0.2.html` | Исходные интерактивные этюды, токены и SVG-иконки; handoff-версия показывает только C. |
| `OptiBuy_Screens_Part1_v0.1.html` | Неизменённый прототип главной, каталога и товара. Из него извлечены demo-data. |
| `OptiBuy_MVP_User_Stories_Contract_v1.0.md` | Неизменённый сценарный контракт в `docs/`. |

Векторные логотипы — реконструкция утверждённого брендборда, как отмечено в исходном README архива. Не объявлять их оригинальными дизайнерскими исходниками.

Предметные иллюстрации и встроенные фото-фрагменты screen-прототипа — демонстрационные материалы предыдущего концепта, а не подтверждённые снимки поставщика или товара. Для коммерческого запуска заменить/проверить фактические продуктовые изображения и права. Не использовать лица/логотипы реальных компаний для ложных отзывов.

SVG-иконки — исходные этюды UI Lab. Файлы библиотек Lucide, Animate UI и Material Symbols в пакет не включены. Бинарных шрифтов в архиве нет; HTML подгружает Onest/Unbounded через Google Fonts.

## Проверено для задания на создание репозитория (28.10.2026)

- OpenAI: инструкции `AGENTS.md` — https://developers.openai.com/codex/guides/agents-md
- OpenAI: durable project guidance — https://developers.openai.com/cookbook/examples/codex/iterating-development-workflows-with-codex
- GitHub CLI: `gh repo create` — https://cli.github.com/manual/gh_repo_create
- GitHub CLI: `gh auth status` — https://cli.github.com/manual/gh_auth_status

CLI-параметры могут измениться; перед выполнением использовать установленный `gh ... --help`. Сам пакет не обращается к GitHub.

## Дизайн-референсы из исходного UI Lab

ABR/abr+, Choco, REKKI, Cheetah/Whipsaw, Faire, Google Design / Material Expressive — ориентиры, а не source-код продукта и не лицензия на чужие экраны. Исходные ссылки:
- https://www.abr.kz/
- https://help.choco.com/en/articles/6572852-how-to-view-a-supplier-s-catalog
- https://rekki.com/app
- https://www.whipsaw.com/work/wholesale-marketplace
- https://www.faire.com/retailers/app
- https://design.google/library/expressive-material-design-google-research

На этапе репозитория не нужно заново генерировать стиль по этим референсам: пользователь уже выбрал C.
