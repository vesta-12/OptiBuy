// Проверка эталонных ответов контрактов (B0-13).
// Эталоны лежат в docs/api/fixtures/<область>/<имя>.json, контракты — в docs/api/*.md.
// Скрипт без зависимостей, кроме typescript: собирает типы контракта в один модуль,
// проверяет каждый эталон как `const f: <type> = <body>` и сверяет покрытие эндпоинтов и кодов ошибок.
import { readFileSync, readdirSync, statSync, existsSync } from 'node:fs'
import { dirname, join, relative, resolve, sep } from 'node:path'
import { fileURLToPath } from 'node:url'
import ts from 'typescript'

const here = dirname(fileURLToPath(import.meta.url))
export const API_DIR = resolve(here, '../../docs/api')
export const FIXTURES_DIR = join(API_DIR, 'fixtures')

/** Файлы контракта в области проверки (09-reports — без эталонов; в 08-admin раздел «Этап 3» без эталонов, см. BODY_EXCEPTIONS). */
export const CONTRACT_FILES = [
  'README.md',
  '01-identity.md',
  '02-reference.md',
  '03-catalog.md',
  '04-procurement.md',
  '05-relationships.md',
  '06-supplier.md',
  '07-files.md',
  '08-admin.md',
  '10-sourcing.md',
  '11-analytics.md',
]

/**
 * Эндпоинты, которые правило «нет тела» не классифицирует. Значение: true — тело JSON есть
 * (эталон обязателен), false — тела нет или строка только ссылается на другой эндпоинт.
 * Ключ — точный текст эндпоинта из таблицы.
 */
export const BODY_EXCEPTIONS = {
  // 05-relationships: ссылка на `GET …/purchases` из 04, отдельного ответа у строки нет.
  'GET …/purchases?supplierId={supplier.id}': false,
  // 08-admin, «Этап 3 — уточняется»: контракт очередей не зафиксирован, эталонов нет до B3-*.
  'GET /api/admin/verification-requests': false,
  'POST /api/admin/verification-requests/{id}/decision': false,
  'GET /api/admin/documents': false,
  'POST /api/admin/documents/{id}/verification': false,
  'GET /api/admin/matches': false,
  'POST /api/admin/matches/{offerId}': false,
  'GET /api/admin/suppliers/{supplierId}/data-quality': false,
}

/** Поля Problem, описанные контрактом; всё остальное — «дополнительные поля кода». */
export const PROBLEM_FIELDS = ['status', 'title', 'detail', 'instance', 'code', 'errors', 'requestId']

const ENVELOPE_KEYS = ['endpoint', 'status', 'type', 'description', 'body']
const ENDPOINT_RE = /^(GET|POST|PUT|PATCH|DELETE) (\/api\/|…\/)/

/** Читает документы контракта с диска: { 'README.md': '...' }. */
export const readDocs = (dir = API_DIR, files = CONTRACT_FILES) =>
  Object.fromEntries(files.map(file => [file, readFileSync(join(dir, file), 'utf8')]))

// ---------------------------------------------------------------- типы контракта

/** Блоки ```ts одного документа: [{ file, line, code }], line — строка первой строки кода. */
const tsBlocks = (file, markdown) => {
  const blocks = []
  const lines = markdown.split(/\r?\n/)
  let current = null
  lines.forEach((text, index) => {
    if (current) {
      if (/^```\s*$/.test(text)) {
        blocks.push(current)
        current = null
      }
      else current.code.push(text)
    }
    else if (/^```ts\s*$/.test(text)) current = { file, line: index + 2, code: [] }
  })
  return blocks.map(block => ({ ...block, code: block.code.join('\n') }))
}

/** Собирает исходник модуля и сегменты для обратного отображения строк. */
const composeContract = (docs) => {
  const lines = ['export {}']
  const segments = []
  for (const [file, markdown] of Object.entries(docs)) {
    for (const block of tsBlocks(file, markdown)) {
      lines.push(`// ---- ${file}:${block.line}`)
      const start = lines.length + 1
      lines.push(...block.code.split('\n'))
      segments.push({ kind: 'contract', file, start, end: lines.length, sourceLine: block.line })
    }
  }
  return { lines, segments }
}

/** Все блоки ```ts контракта одним TypeScript-модулем (`export {}` — чтобы не конфликтовать с DOM). */
export const extractContractTypes = (docs = readDocs()) => `${composeContract(docs).lines.join('\n')}\n`

// ---------------------------------------------------------------- эталоны

const walkJson = (dir) => {
  if (!existsSync(dir)) return []
  return readdirSync(dir).flatMap((name) => {
    const full = join(dir, name)
    if (statSync(full).isDirectory()) return walkJson(full)
    return name.endsWith('.json') ? [full] : []
  }).sort()
}

/** Проверяет оболочку эталона; возвращает список проблем (пустой — всё хорошо). */
export const envelopeProblems = (value) => {
  if (value === null || typeof value !== 'object' || Array.isArray(value)) return ['корень — не объект']
  const problems = []
  for (const key of ENVELOPE_KEYS) {
    if (!(key in value)) problems.push(`нет ключа "${key}"`)
  }
  if ('endpoint' in value && !(typeof value.endpoint === 'string' && ENDPOINT_RE.test(value.endpoint))) {
    problems.push('"endpoint" должен быть вида "GET /api/…" или "GET …/путь" (как в таблице контракта)')
  }
  if ('status' in value && !(Number.isInteger(value.status) && value.status >= 100 && value.status <= 599)) {
    problems.push('"status" должен быть целым 100–599')
  }
  if ('type' in value && !(typeof value.type === 'string' && value.type.trim() !== '')) {
    problems.push('"type" должен быть непустой строкой')
  }
  if ('description' in value && !(typeof value.description === 'string' && value.description.trim() !== '')) {
    problems.push('"description" должен быть непустой строкой')
  }
  return problems
}

/**
 * Читает docs/api/fixtures/**.json. Возвращает [{ path, ...конверт }], где path относителен docs/api
 * (с «/»). Нечитаемый JSON или неверная оболочка — исключение с именем файла.
 */
export const loadFixtures = (dir = FIXTURES_DIR) => {
  const base = dirname(dir)
  return walkJson(dir).map((full) => {
    const path = relative(base, full).split(sep).join('/')
    let data
    try {
      data = JSON.parse(readFileSync(full, 'utf8'))
    }
    catch (error) {
      throw new Error(`${path}: некорректный JSON (${error.message})`, { cause: error })
    }
    const problems = envelopeProblems(data)
    if (problems.length > 0) throw new Error(`${path}: неверная оболочка эталона — ${problems.join('; ')}`)
    return { path, ...data }
  })
}

// ---------------------------------------------------------------- проверка типов

/**
 * Исходник проверки: модуль контракта + `const f_<n>: <type> = <body>;` на эталон.
 * Типизированная переменная, а не импорт JSON: так литеральные юнионы ('KZT') не расширяются
 * до string, а у литерала объекта работает проверка лишних полей.
 * Возвращает { source, segments } — сегменты описывают, какому файлу принадлежат строки.
 */
export const buildCheckSource = (fixtures, docs = readDocs()) => {
  const { lines, segments } = composeContract(docs)
  fixtures.forEach((fixture, index) => {
    lines.push(`// ---- ${fixture.path}`)
    const body = JSON.stringify(fixture.body, null, 2) ?? 'undefined'
    const text = `const f_${index}: ${fixture.type} = ${body};`.split('\n')
    const start = lines.length + 1
    lines.push(...text)
    segments.push({ kind: 'fixture', file: fixture.path, start, end: lines.length, sourceLine: 1 })
  })
  return { source: `${lines.join('\n')}\n`, segments }
}

const VIRTUAL_FILE = 'contract-check.ts'
const libCache = new Map()

const compilerOptions = {
  strict: true,
  noEmit: true,
  target: ts.ScriptTarget.ES2022,
  lib: ['lib.es2022.d.ts'],
  types: [],
  skipLibCheck: true,
  exactOptionalPropertyTypes: false,
}

/** Компилирует исходник в памяти; возвращает [{ file, line, message, code }]. */
export const typecheckSource = ({ source, segments }) => {
  const defaultHost = ts.createCompilerHost(compilerOptions)
  const host = {
    ...defaultHost,
    getSourceFile: (name, languageVersion) => {
      if (name === VIRTUAL_FILE) return ts.createSourceFile(name, source, languageVersion, true)
      if (!libCache.has(name)) libCache.set(name, defaultHost.getSourceFile(name, languageVersion))
      return libCache.get(name)
    },
    fileExists: name => name === VIRTUAL_FILE || defaultHost.fileExists(name),
    readFile: name => (name === VIRTUAL_FILE ? source : defaultHost.readFile(name)),
    writeFile: () => {},
  }
  const program = ts.createProgram([VIRTUAL_FILE], compilerOptions, host)
  const diagnostics = [
    ...program.getOptionsDiagnostics(),
    ...program.getSyntacticDiagnostics(),
    ...program.getSemanticDiagnostics(),
  ]
  return diagnostics.map((diagnostic) => {
    const message = ts.flattenDiagnosticMessageText(diagnostic.messageText, '\n')
    if (!diagnostic.file || diagnostic.start === undefined) {
      return { file: '(global)', line: 0, message, code: diagnostic.code }
    }
    const line = diagnostic.file.getLineAndCharacterOfPosition(diagnostic.start).line + 1
    const segment = segments.find(item => line >= item.start && line <= item.end)
    return segment
      ? { file: segment.file, line: line - segment.start + segment.sourceLine, message, code: diagnostic.code }
      : { file: `(${VIRTUAL_FILE})`, line, message, code: diagnostic.code }
  })
}

/** Типы контракта + эталоны. `fixtures: []` — проверка самого контракта. */
export const typecheck = ({ fixtures = loadFixtures(), docs = readDocs() } = {}) =>
  typecheckSource(buildCheckSource(fixtures, docs))

// ---------------------------------------------------------------- эндпоинты

const splitRow = line =>
  line.trim().replace(/^\|/, '').replace(/\|$/, '').split(/(?<!\\)\|/).map(cell => cell.trim())

const unescapeCell = cell => cell.replace(/\\\|/g, '|')

const ROW_RE = /^\|\s*`((?:GET|POST|PUT|PATCH|DELETE) [^`]+)`/

/**
 * Часть ответа строки: после первой стрелки «→» во втором столбце; если стрелки нет
 * (таблицы 02-reference и строка download) — весь второй столбец.
 */
const responsePart = (cell) => {
  const arrow = cell.indexOf('→')
  return (arrow === -1 ? cell : cell.slice(arrow + 1)).trim()
}

/** true, если у ответа есть тело JSON. Только статусы / переход / пустота — тела нет. */
export const hasJsonBody = (responseText) => {
  const text = responseText.trim()
  if (text === '') return false
  const status = text.match(/^`(\d{3})(?:\s+([^`]*))?`/)
  if (status) return Boolean(status[2] && status[2].trim())
  return true
}

/** Строки таблиц эндпоинтов: [{ endpoint, file, responseText, hasBody, exception }]. */
export const endpoints = (docs = readDocs()) => {
  const result = []
  for (const [file, markdown] of Object.entries(docs)) {
    for (const line of markdown.split(/\r?\n/)) {
      const match = line.match(ROW_RE)
      if (!match) continue
      const endpoint = unescapeCell(match[1])
      const cells = splitRow(line)
      const responseText = unescapeCell(responsePart(cells[1] ?? ''))
      const exception = endpoint in BODY_EXCEPTIONS
      const hasBody = exception ? BODY_EXCEPTIONS[endpoint] : hasJsonBody(responseText)
      result.push({ endpoint, file, responseText, hasBody, exception })
    }
  }
  return result
}

// ---------------------------------------------------------------- коды ошибок

/**
 * Все упоминания кодов ошибок: [{ code, status, file, line, source }].
 * source 'table' — таблица ошибок (заголовок «| `code` |», статус из столбца HTTP);
 * source 'prose' — фрагмент `409 CODE` (статус и код в одном code span) или `CODE` (409) (код в code span,
 * статус в скобках следом) в любом месте текста.
 */
export const errorCodeMentions = (docs = readDocs()) => {
  const result = []
  for (const [file, markdown] of Object.entries(docs)) {
    const lines = markdown.split(/\r?\n/)
    lines.forEach((text, index) => {
      for (const match of text.matchAll(/`([1-5][0-9]{2}) ([A-Z][A-Z0-9_]+)`/g)) {
        result.push({ code: match[2], status: Number(match[1]), file, line: index + 1, source: 'prose' })
      }
      for (const match of text.matchAll(/`([A-Z][A-Z0-9_]+)`\s*\(([1-5][0-9]{2})[,)\s]/g)) {
        result.push({ code: match[1], status: Number(match[2]), file, line: index + 1, source: 'prose' })
      }
      if (!/^\|\s*`code`\s*\|\s*HTTP\s*\|/.test(text)) return
      for (let row = index + 2; row < lines.length && lines[row].trim().startsWith('|'); row += 1) {
        const cells = splitRow(lines[row])
        const match = (cells[0] ?? '').match(/^`([A-Z][A-Z0-9_]*)`$/)
        const status = Number.parseInt(cells[1] ?? '', 10)
        if (match) result.push({ code: match[1], status, file, line: row + 1, source: 'table' })
      }
    })
  }
  return result
}

/** Коды ошибок без повторов (первое упоминание, таблицы раньше текста): [{ code, status, file, line, source }]. */
export const errorCodes = (docs = readDocs()) => {
  const seen = new Map()
  const mentions = errorCodeMentions(docs)
  for (const mention of [...mentions.filter(m => m.source === 'table'), ...mentions.filter(m => m.source === 'prose')]) {
    if (!seen.has(mention.code)) seen.set(mention.code, mention)
  }
  return [...seen.values()]
}

/** Коды, у которых в контракте названы разные HTTP-статусы: [{ code, statuses, places }]. */
export const errorCodeConflicts = (docs = readDocs()) => {
  const byCode = new Map()
  for (const mention of errorCodeMentions(docs)) {
    if (!byCode.has(mention.code)) byCode.set(mention.code, [])
    byCode.get(mention.code).push(mention)
  }
  return [...byCode.entries()]
    .map(([code, list]) => ({
      code,
      statuses: [...new Set(list.map(m => m.status))],
      places: list.map(m => `${m.status} ${m.file}:${m.line}`),
    }))
    .filter(item => item.statuses.length > 1)
}

// ---------------------------------------------------------------- проверки покрытия

const isProblem = fixture => fixture.type === 'Problem'

/** Проблемы Problem-эталонов: [{ path, problems: string[] }]. */
export const problemFixtureIssues = fixtures =>
  fixtures.filter(isProblem).flatMap((fixture) => {
    const { body } = fixture
    const problems = []
    if (fixture.status < 400) problems.push(`status ${fixture.status} — не ошибка`)
    if (body === null || typeof body !== 'object' || Array.isArray(body)) {
      return [{ path: fixture.path, problems: [...problems, 'body — не объект'] }]
    }
    if (body.status !== fixture.status) problems.push(`body.status (${body.status}) ≠ status (${fixture.status})`)
    if (typeof body.code !== 'string' || !/^[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$/.test(body.code)) {
      problems.push('body.code должен быть UPPER_SNAKE')
    }
    if (typeof body.requestId !== 'string' || body.requestId.trim() === '') {
      problems.push('body.requestId должен быть непустой строкой')
    }
    for (const [key, value] of Object.entries(body)) {
      if (!PROBLEM_FIELDS.includes(key) && value === null) {
        problems.push(`доп. поле "${key}" равно null — по контракту его не присылают`)
      }
    }
    return problems.length > 0 ? [{ path: fixture.path, problems }] : []
  })

/**
 * Problem-эталоны, чей код не объявлен в контракте или чей статус не равен объявленному.
 * Код с несколькими статусами пропускается: конфликт сообщает errorCodeConflicts.
 * mentions — результат errorCodeMentions. Возвращает [{ path, problems: string[] }].
 */
export const problemCodeIssues = (fixtures, mentions) => {
  const declared = new Map()
  for (const mention of mentions) {
    if (!declared.has(mention.code)) declared.set(mention.code, new Set())
    declared.get(mention.code).add(mention.status)
  }
  return fixtures.filter(isProblem).flatMap((fixture) => {
    const code = fixture.body?.code
    if (typeof code !== 'string') return []
    const statuses = declared.get(code)
    if (!statuses) return [{ path: fixture.path, problems: [`код ${code} не объявлен в контракте`] }]
    if (statuses.size === 1 && !statuses.has(fixture.status)) {
      return [{ path: fixture.path, problems: [`код ${code}: статус эталона ${fixture.status}, контракт объявляет ${[...statuses][0]}`] }]
    }
    return []
  })
}

/** Статус успеха строки таблицы: явный (`201 Cart`, `202 {…}`) из начала ответа или 200, если он не назван. */
export const expectedSuccessStatus = (responseText) => {
  const match = responseText.trim().match(/^`(\d{3})(?:[\s`])/)
  return match ? Number(match[1]) : 200
}

/** Эталоны 2xx, чей статус не равен статусу строки таблицы. Возвращает [{ path, problems }]. */
export const successStatusIssues = (fixtures, endpointRows) => {
  const byEndpoint = new Map()
  for (const row of endpointRows) if (!byEndpoint.has(row.endpoint)) byEndpoint.set(row.endpoint, row)
  return fixtures.filter(f => f.status >= 200 && f.status < 300).flatMap((fixture) => {
    const row = byEndpoint.get(fixture.endpoint)
    if (!row) return [] // сирот ловит orphanFixtures
    const expected = expectedSuccessStatus(row.responseText)
    return expected === fixture.status
      ? []
      : [{ path: fixture.path, problems: [`статус эталона ${fixture.status}, строка контракта (${row.file}) задаёт ${expected}`] }]
  })
}

/** Эндпоинты с телом JSON без эталона со статусом 2xx. */
export const endpointsWithoutFixture = (fixtures, endpointRows) => {
  const covered = new Set(fixtures.filter(f => f.status >= 200 && f.status < 300).map(f => f.endpoint))
  return endpointRows.filter(row => row.hasBody && !covered.has(row.endpoint))
}

/** Эталоны, чей эндпоинт не совпадает ни с одной строкой таблиц. */
export const orphanFixtures = (fixtures, endpointRows) => {
  const known = new Set(endpointRows.map(row => row.endpoint))
  return fixtures.filter(f => !known.has(f.endpoint))
}

/** Коды ошибок из таблиц, которых нет ни в одном Problem-эталоне. */
export const uncoveredErrorCodes = (fixtures, codes) => {
  const seen = new Set(fixtures.filter(isProblem).map(f => f.body?.code))
  return codes.filter(item => !seen.has(item.code))
}

// ---------------------------------------------------------------- CLI

const report = (title, items, format) => {
  console.log(`${title}: ${items.length}`)
  for (const item of items) console.log(`  - ${format(item)}`)
}

const main = () => {
  const docs = readDocs()
  const fixtures = loadFixtures()
  const rows = endpoints(docs)
  const codes = errorCodes(docs)
  const diagnostics = typecheck({ fixtures, docs })
  const problems = problemFixtureIssues(fixtures)
  const uncoveredEndpoints = endpointsWithoutFixture(fixtures, rows)
  const orphans = orphanFixtures(fixtures, rows)
  const uncodes = uncoveredErrorCodes(fixtures, codes)
  const conflicts = errorCodeConflicts(docs)
  const codeIssues = problemCodeIssues(fixtures, errorCodeMentions(docs))
  const statusIssues = successStatusIssues(fixtures, rows)

  console.log(`Эталонов: ${fixtures.length}; эндпоинтов в таблицах: ${rows.length}; кодов ошибок: ${codes.length}`)
  report('Исключения «есть ли тело» (BODY_EXCEPTIONS)', rows.filter(r => r.exception),
    r => `${r.endpoint} → тело: ${r.hasBody} (${r.file})`)
  report('Ошибки типов', diagnostics, d => `${d.file}:${d.line} TS${d.code} ${d.message.split('\n')[0]}`)
  report('Некорректные Problem', problems, p => `${p.path}: ${p.problems.join('; ')}`)
  report('Эндпоинты с телом без эталона 2xx', uncoveredEndpoints, r => `${r.endpoint} (${r.file})`)
  report('Эталоны-сироты', orphans, f => `${f.path}: ${f.endpoint}`)
  report('Коды ошибок без Problem-эталона', uncodes, c => `${c.status} ${c.code} (${c.file}:${c.line})`)
  report('Коды с разными статусами в контракте', conflicts, c => `${c.code}: ${c.places.join(', ')}`)
  report('Problem: код не объявлен или статус не как в контракте', codeIssues, p => `${p.path}: ${p.problems.join('; ')}`)
  report('Эталоны 2xx со статусом не как в контракте', statusIssues, p => `${p.path}: ${p.problems.join('; ')}`)

  const failed = [diagnostics, problems, uncoveredEndpoints, orphans, uncodes, conflicts, codeIssues, statusIssues].some(list => list.length > 0)
  process.exitCode = failed ? 1 : 0
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) main()
