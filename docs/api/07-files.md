# 07 · Файлы

Модуль BE: `shared` (files), хранилище — S3-совместимое (`D-11`, `K-6`). Функции: F-FIL-*.

```ts
type FilePurpose = 'DOCUMENT' | 'VERIFICATION' | 'PRICE_LIST' | 'LOGO'
type FileRef = {
  id: Uuid
  name: string                             // исходное имя, очищенное от путей и управляющих символов
  contentType: string
  size: number                             // байты
  purpose: FilePurpose
  status: 'PROCESSING' | 'READY' | 'REJECTED'
  uploadedAt: Instant
}
```

| Метод и путь | Тело → ответ | Право | Статус |
|---|---|---|---|
| `POST /api/organizations/{orgId}/files` | `multipart`: `file`, `purpose` → `201 FileRef` | по назначению: `DOCUMENT` — `DOCUMENTS_MANAGE`; `VERIFICATION`, `LOGO` — `PROFILE_MANAGE`; `PRICE_LIST` — `CATALOG_MANAGE` или `SUPPLIERS_MANAGE` | план |
| `GET /api/organizations/{orgId}/files/{fileId}` | → `FileRef` | участник организации | план |
| `GET /api/files/{fileId}/download?inline=false` | `302` на короткоживущую подписанную ссылку S3; `404` без доступа | по объекту, к которому привязан файл | план |

**Допустимые форматы и лимиты** (`D-11`). Размеры — предложение, нужно согласование:
| Назначение | Форматы | Размер |
|---|---|---|
| `DOCUMENT`, `VERIFICATION` | PDF, JPG, PNG | до 10 МБ |
| `PRICE_LIST` | XLSX, CSV | до 5 МБ |
| `LOGO` | JPG, PNG | до 2 МБ |

Правила:
- **Тип файла** определяется по содержимому, а не по расширению. Несовпадение → `415 UNSUPPORTED_MEDIA_TYPE`, превышение размера → `413 PAYLOAD_TOO_LARGE`.
- **Доступ к скачиванию** определяется объектом, к которому привязан файл:
  - публичный документ поставщика — любому вошедшему пользователю;
  - `ON_REQUEST` — только участникам организации-поставщика;
  - прайс-лист — только загрузившей организации;
  - файлы верификации — организации и оператору.
- **Подписанная ссылка** живёт до 60 секунд и не попадает в логи. Ключи объектов в S3 случайные, имена файлов в них не используются.
- **Непривязанные файлы** удаляются через 24 часа после загрузки.
- **EXIF** у изображений удаляется при обработке (`PROCESSING` → `READY`).
- **Антивирус** — открытый вопрос (`OPEN-06`). Статус `PROCESSING` оставлен под него.
