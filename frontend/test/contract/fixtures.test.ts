import { describe, expect, it } from 'vitest'
import {
  endpoints,
  endpointsWithoutFixture,
  envelopeProblems,
  errorCodeConflicts,
  errorCodes,
  extractContractTypes,
  hasJsonBody,
  loadFixtures,
  orphanFixtures,
  problemFixtureIssues,
  readDocs,
  typecheck,
  uncoveredErrorCodes,
} from '../../scripts/contract-fixtures.mjs'
import type { Fixture } from '../../scripts/contract-fixtures.mjs'

// Эталонные ответы контрактов (B0-13): docs/api/fixtures/**.json проверяются против типов docs/api/*.md.
const docs = readDocs()
const rows = endpoints(docs)
const codes = errorCodes(docs)
let loadError: Error | undefined
let fixtures: Fixture[] = []
try {
  fixtures = loadFixtures()
}
catch (error) {
  loadError = error as Error
}

const fake = (overrides: Partial<Fixture>): Fixture => ({
  path: 'fixtures/common/fake.json',
  endpoint: 'GET /api/fake',
  status: 200,
  type: 'Money',
  description: 'Проверочный эталон',
  body: { amount: '100', currency: 'KZT' },
  ...overrides,
})

describe('контракт', () => {
  it('типы контракта сами по себе компилируются', () => {
    expect(extractContractTypes(docs)).toContain('export {}')
    const diagnostics = typecheck({ fixtures: [], docs })
    expect(diagnostics.map(d => `${d.file}:${d.line} ${d.message}`)).toEqual([])
  })

  it('таблицы эндпоинтов и кодов ошибок разобраны', () => {
    expect(rows.length).toBeGreaterThan(100)
    expect(codes.length).toBeGreaterThan(20)
  })
})

describe('эталоны', () => {
  it('у каждого эталона корректная оболочка', () => {
    expect(loadError?.message).toBeUndefined()
    // loadFixtures бросает исключение с именем файла; здесь повторно проверяем уже загруженное.
    const broken = fixtures
      .map(f => ({ path: f.path, problems: envelopeProblems(f) }))
      .filter(item => item.problems.length > 0)
    expect(broken).toEqual([])
  })

  it('каждый эталон соответствует типу контракта', () => {
    const diagnostics = typecheck({ fixtures, docs })
    expect(diagnostics.map(d => `${d.file}:${d.line} TS${d.code} ${d.message.split('\n')[0]}`)).toEqual([])
  })

  it('у каждого эндпоинта с телом JSON есть эталон со статусом 2xx', () => {
    const missing = endpointsWithoutFixture(fixtures, rows)
    expect(missing.map(row => `${row.endpoint} (${row.file})`)).toEqual([])
  })

  it('нет эталонов-сирот: endpoint совпадает со строкой таблицы', () => {
    const orphans = orphanFixtures(fixtures, rows)
    expect(orphans.map(f => `${f.path}: ${f.endpoint}`)).toEqual([])
  })

  it('каждый код ошибки из таблиц есть хотя бы в одном Problem-эталоне', () => {
    const missing = uncoveredErrorCodes(fixtures, codes)
    expect(missing.map(item => `${item.code} (${item.file})`)).toEqual([])
  })

  it('в контракте у кода ошибки один HTTP-статус', () => {
    expect(errorCodeConflicts(docs).map(c => `${c.code}: ${c.places.join(', ')}`)).toEqual([])
  })

  it('Problem-эталоны соблюдают правила README', () => {
    const issues = problemFixtureIssues(fixtures)
    expect(issues.map(item => `${item.path}: ${item.problems.join('; ')}`)).toEqual([])
  })
})

describe('самопроверка инфраструктуры', () => {
  it('ловит неверное значение литерального типа', () => {
    const diagnostics = typecheck({
      fixtures: [fake({ body: { amount: '100', currency: 'USD' } })],
      docs,
    })
    expect(diagnostics.length).toBeGreaterThan(0)
    expect(diagnostics[0]!.file).toBe('fixtures/common/fake.json')
  })

  it('ловит лишнее поле', () => {
    const diagnostics = typecheck({
      fixtures: [fake({ body: { amount: '100', currency: 'KZT', surprise: 1 } })],
      docs,
    })
    expect(diagnostics.some(d => d.message.includes('surprise'))).toBe(true)
  })

  it('принимает верный эталон', () => {
    expect(typecheck({ fixtures: [fake({})], docs })).toEqual([])
  })

  it('относит ошибку внутри контракта к файлу контракта', () => {
    const broken = { ...docs, 'README.md': `${docs['README.md']}\n\`\`\`ts\ntype Broken = Missing\n\`\`\`\n` }
    const diagnostics = typecheck({ fixtures: [], docs: broken })
    expect(diagnostics.some(d => d.file === 'README.md')).toBe(true)
  })

  it('собирает коды ошибок из текста и таблиц, находит разные статусы', () => {
    const md = [
      '| `code` | HTTP | Когда |',
      '|---|---|---|',
      '| `TABLE_ONE` | 409 | x |',
      '| `BOTH` | 400 | x |',
      '',
      'Повтор → `409 ITEM_ALREADY_IN_CART`, поле `itemId`; ещё `403 BOTH` и `409 ITEM_ALREADY_IN_CART`.',
      'Не код: `409`, `GET /api`, `Cart`.',
    ].join('\n')
    const found = errorCodes({ 'X.md': md })
    expect(found.map(c => `${c.status} ${c.code}`).sort()).toEqual(['400 BOTH', '409 ITEM_ALREADY_IN_CART', '409 TABLE_ONE'])
    expect(errorCodeConflicts({ 'X.md': md })).toEqual([
      { code: 'BOTH', statuses: [400, 403], places: ['400 X.md:4', '403 X.md:6'] },
    ])
  })

  it('находит эталон-сироту', () => {
    const orphans = orphanFixtures([fake({ endpoint: 'GET /api/no-such-route' })], rows)
    expect(orphans).toHaveLength(1)
  })

  it('находит эндпоинт без эталона и код без Problem', () => {
    expect(endpointsWithoutFixture([], rows).length).toBeGreaterThan(0)
    expect(uncoveredErrorCodes([], codes)).toHaveLength(codes.length)
  })

  it('проверяет правила Problem', () => {
    const base = {
      type: 'Problem',
      status: 404,
      body: { status: 404, title: 'Not Found', detail: 'x', instance: '/api/x', code: 'NOT_FOUND', requestId: 'r-1' },
    }
    expect(problemFixtureIssues([fake(base)])).toEqual([])
    const bad = fake({
      ...base,
      body: { ...base.body, status: 400, code: 'not_found', requestId: '', missing: null },
    })
    expect(problemFixtureIssues([bad])[0]!.problems).toHaveLength(4)
  })

  it('классифицирует ответы без тела', () => {
    expect(hasJsonBody('`204`')).toBe(false)
    expect(hasJsonBody('`202` всегда')).toBe(false)
    expect(hasJsonBody('`302` к провайдеру')).toBe(false)
    expect(hasJsonBody('`200 Me`')).toBe(true)
    expect(hasJsonBody('`202 {resendAfterSeconds, expiresInSeconds}`')).toBe(true)
    expect(hasJsonBody('`Page<Organization>`; сортировка')).toBe(true)
  })

  it('отклоняет неверную оболочку', () => {
    expect(envelopeProblems({ endpoint: 'GET /x', status: 99, type: '' })).not.toEqual([])
  })
})
