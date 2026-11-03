# 09 · Отчёты (P1)

Модуль BE: `procurement`. Функции: F-REP-*. Решения: `D-14` (роль аналитика).

Пути `/api/organizations/{cafeOrgId}/reports/…`, право `REPORTS_READ`, в пределах `branchScope`.

```ts
type SpendReport = {
  period: { from: LocalDate; to: LocalDate }
  basis: 'CONFIRMED_BY_USER'               // только подзаказы, отмеченные пользователем как подтверждённые
  groupBy: 'SUPPLIER' | 'CATEGORY' | 'BRANCH' | 'MONTH'
  rows: {
    key: string
    label: string
    confirmedTotal: Money                  // сумма известных значений
    subOrdersCount: number
    withUnknownTotal: number               // сколько подзаказов без полного известного итога
  }[]
}
```
| Метод и путь | Параметры → ответ | Статус | Функция |
|---|---|---|---|
| `GET …/reports/spend` | `from`, `to`, `groupBy`, `branchId?` → `SpendReport` | план (P1) | F-REP-01 |
| `GET …/reports/purchases.csv` | `from`, `to`, `branchId?` → `text/csv` (UTF-8 с BOM для Excel) | план (P1) | F-REP-02 |

Правила:
- Отчёт строится только по фактам, отмеченным пользователем: «подготовлено» и «рассчитано» в расходы не входят.
- Нет «экономии», если нет явно выбранной сопоставимой базы (§8.9).
- Подзаказы с неизвестным итогом не превращаются в 0 — они считаются отдельно в `withUnknownTotal`.
