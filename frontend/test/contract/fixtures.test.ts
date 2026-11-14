import { describe, expect, it } from 'vitest'
import {
  endpoints,
  endpointsWithoutFixture,
  envelopeProblems,
  errorCodeConflicts,
  errorCodeMentions,
  errorCodes,
  expectedSuccessStatus,
  extractContractTypes,
  hasJsonBody,
  loadFixtures,
  orphanFixtures,
  problemCodeIssues,
  problemFixtureIssues,
  readDocs,
  successStatusIssues,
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

  it('код каждого Problem-эталона объявлен в контракте, статус эталона равен объявленному', () => {
    const issues = problemCodeIssues(fixtures, errorCodeMentions(docs))
    expect(issues.map(item => `${item.path}: ${item.problems.join('; ')}`)).toEqual([])
  })

  it('статус каждого эталона 2xx равен статусу строки таблицы (не назван — 200)', () => {
    const issues = successStatusIssues(fixtures, rows)
    expect(issues.map(item => `${item.path}: ${item.problems.join('; ')}`)).toEqual([])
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

  it('извлекает код со статусом в скобках: `CODE` (400), `CODE` (409, пояснение)', () => {
    const md = 'Ошибки: `BIN_INVALID` (400), `BIN_TAKEN` (409, у поставщиков БИН уникален). Не код: `Cart` (see).'
    expect(errorCodeMentions({ 'X.md': md }).map(m => `${m.status} ${m.code}`)).toEqual(['400 BIN_INVALID', '409 BIN_TAKEN'])
  })

  it('находит Problem с чужим статусом и выдуманным кодом', () => {
    const problem = (code: string, status: number) => fake({
      type: 'Problem',
      status,
      body: { status, title: 'x', detail: 'x', instance: '/api/x', code, requestId: 'r-1' },
    })
    const mentions = errorCodeMentions(docs)
    const declared = mentions.find(m => m.code === 'CART_CHECKED_OUT')!
    expect(problemCodeIssues([problem('CART_CHECKED_OUT', declared.status)], mentions)).toEqual([])
    const wrongStatus = problemCodeIssues([problem('CART_CHECKED_OUT', 422)], mentions)
    expect(wrongStatus).toHaveLength(1)
    expect(wrongStatus[0]!.problems[0]).toContain('CART_CHECKED_OUT')
    const invented = problemCodeIssues([problem('TOTALLY_MADE_UP', 400)], mentions)
    expect(invented[0]!.problems[0]).toContain('не объявлен')
  })

  it('код с несколькими статусами в контракте проверка статуса пропускает', () => {
    const mentions = [
      { code: 'X', status: 400, file: 'a.md', line: 1, source: 'table' as const },
      { code: 'X', status: 403, file: 'a.md', line: 2, source: 'prose' as const },
    ]
    const body = { status: 500, title: 'x', detail: 'x', instance: '/', code: 'X', requestId: 'r' }
    expect(problemCodeIssues([fake({ type: 'Problem', status: 500, body })], mentions)).toEqual([])
  })

  it('выводит статус успеха из строки таблицы', () => {
    expect(expectedSuccessStatus('`201 Cart`')).toBe(201)
    expect(expectedSuccessStatus('`202 {resendAfterSeconds}`')).toBe(202)
    expect(expectedSuccessStatus('`Page<Member>`; сортировка')).toBe(200)
    expect(expectedSuccessStatus('`Me`')).toBe(200)
  })

  it('находит эталон 2xx с неверным статусом', () => {
    const row = { endpoint: 'GET /api/fake', file: 'X.md', responseText: '`201 Money`', hasBody: true, exception: false }
    expect(successStatusIssues([fake({ status: 201 })], [row])).toEqual([])
    expect(successStatusIssues([fake({ status: 200 })], [row])).toHaveLength(1)
    const plain = { ...row, responseText: '`Money`' }
    expect(successStatusIssues([fake({ status: 201 })], [plain])).toHaveLength(1)
    expect(successStatusIssues([fake({ status: 200 })], [plain])).toEqual([])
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
