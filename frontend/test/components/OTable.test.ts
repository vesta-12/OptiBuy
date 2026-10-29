import { describe, expect, it } from 'vitest'
import { mountSuspended } from '@nuxt/test-utils/runtime'
import OTable from '~/components/ui/OTable.vue'

type Row = { id: string, name: string, price: string | null }

const columns = [
  { key: 'name', label: 'Товар' },
  { key: 'price', label: 'Цена', align: 'end' as const },
]
const rows: Row[] = [
  { id: 'a', name: 'Молоко', price: '7 200 ₸' },
  { id: 'b', name: 'Сироп', price: null },
]
const rowKey = (row: Row) => row.id

describe('OTable', () => {
  it('renders header cells and one row per item', async () => {
    const wrapper = await mountSuspended(OTable, { props: { columns, rows, rowKey, caption: 'Позиции' } })
    expect(wrapper.findAll('thead th').map(th => th.text())).toEqual(['Товар', 'Цена'])
    expect(wrapper.findAll('tbody tr')).toHaveLength(2)
    expect(wrapper.get('caption').text()).toBe('Позиции')
    expect(wrapper.findAll('th')[1]!.classes()).toContain('text-end')
  })

  it('shows a missing value as «Неизвестно», never as 0', async () => {
    const wrapper = await mountSuspended(OTable, { props: { columns, rows, rowKey, caption: 'Позиции' } })
    const lastRow = wrapper.findAll('tbody tr')[1]!
    expect(lastRow.text()).toContain('Неизвестно')
    expect(lastRow.text()).not.toContain('0')
  })

  it('renders a custom cell slot', async () => {
    const wrapper = await mountSuspended(OTable, {
      props: { columns, rows, rowKey, caption: 'Позиции' },
      slots: {
        'cell-price': (scope: { row: Row }) => `цена: ${scope.row.price ?? 'нет'}`,
      },
    })
    const cells = wrapper.findAll('tbody tr')[0]!.findAll('td')
    expect(cells[1]!.text()).toBe('цена: 7 200 ₸')
  })

  it('shows the empty state', async () => {
    const wrapper = await mountSuspended(OTable, { props: { columns, rows: [], rowKey, caption: 'Позиции' } })
    expect(wrapper.findAll('tbody tr')).toHaveLength(1)
    expect(wrapper.get('tbody td').attributes('colspan')).toBe('2')
    expect(wrapper.text()).toContain('Нет данных')
  })

  it('renders the custom empty slot', async () => {
    const wrapper = await mountSuspended(OTable, {
      props: { columns, rows: [], rowKey, caption: 'Позиции' },
      slots: { empty: () => 'Позиций пока нет' },
    })
    expect(wrapper.text()).toContain('Позиций пока нет')
  })

  it('shows skeleton rows and a busy state while loading', async () => {
    const wrapper = await mountSuspended(OTable, {
      props: { columns, rows, rowKey, caption: 'Позиции', loading: true, loadingRows: 3 },
    })
    expect(wrapper.get('table').attributes('aria-busy')).toBe('true')
    expect(wrapper.findAll('tbody tr')).toHaveLength(3)
    expect(wrapper.text()).not.toContain('Молоко')
    expect(wrapper.get('[role="status"]').text()).toBe('Загрузка…')
  })
})
