export type Docs = Record<string, string>
export type Fixture = {
  path: string
  endpoint: string
  status: number
  type: string
  description: string
  body: unknown
}
export type Segment = { kind: 'contract' | 'fixture', file: string, start: number, end: number, sourceLine: number }
export type CheckSource = { source: string, segments: Segment[] }
export type Diagnostic = { file: string, line: number, message: string, code?: number }
export type EndpointRow = { endpoint: string, file: string, responseText: string, hasBody: boolean, exception: boolean }
export type ErrorCode = { code: string, status: number, file: string, line: number, source: 'table' | 'prose' }
export type ErrorCodeConflict = { code: string, statuses: number[], places: string[] }

export const API_DIR: string
export const FIXTURES_DIR: string
export const CONTRACT_FILES: string[]
export const BODY_EXCEPTIONS: Record<string, boolean>
export const PROBLEM_FIELDS: string[]
export function readDocs(dir?: string, files?: string[]): Docs
export function extractContractTypes(docs?: Docs): string
export function envelopeProblems(value: unknown): string[]
export function loadFixtures(dir?: string): Fixture[]
export function buildCheckSource(fixtures: Fixture[], docs?: Docs): CheckSource
export function typecheckSource(check: CheckSource): Diagnostic[]
export function typecheck(options?: { fixtures?: Fixture[], docs?: Docs }): Diagnostic[]
export function hasJsonBody(responseText: string): boolean
export function endpoints(docs?: Docs): EndpointRow[]
export function errorCodeMentions(docs?: Docs): ErrorCode[]
export function errorCodes(docs?: Docs): ErrorCode[]
export function errorCodeConflicts(docs?: Docs): ErrorCodeConflict[]
export function problemFixtureIssues(fixtures: Fixture[]): { path: string, problems: string[] }[]
export function endpointsWithoutFixture(fixtures: Fixture[], rows: EndpointRow[]): EndpointRow[]
export function orphanFixtures(fixtures: Fixture[], rows: EndpointRow[]): Fixture[]
export function uncoveredErrorCodes(fixtures: Fixture[], codes: ErrorCode[]): ErrorCode[]
export function problemCodeIssues(fixtures: Fixture[], mentions: ErrorCode[]): { path: string, problems: string[] }[]
export function expectedSuccessStatus(responseText: string): number
export function successStatusIssues(fixtures: Fixture[], rows: EndpointRow[]): { path: string, problems: string[] }[]
