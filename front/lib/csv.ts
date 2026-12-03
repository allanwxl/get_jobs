/**
 * Escape a single cell value according to RFC-4180 CSV rules.
 */
export function escapeCsvCell(value: unknown): string {
  if (value === null || value === undefined) return ""
  const text = String(value)
  if (/[,"\r\n]/.test(text)) {
    return `"${text.replace(/"/g, '""')}"`
  }
  return text
}

/**
 * Serialize headers and data rows into UTF-8 BOM CSV text.
 */
export function buildCsvContent(
  headers: readonly string[],
  rows: readonly (readonly unknown[])[],
): string {
  const lines = [headers, ...rows].map((row) =>
    row.map((cell) => escapeCsvCell(cell)).join(","),
  )
  return `\uFEFF${lines.join("\r\n")}`
}

/**
 * Generate a UTF-8 BOM CSV file and trigger browser download.
 */
export function downloadCsv(
  filename: string,
  headers: readonly string[],
  rows: readonly (readonly unknown[])[],
): void {
  const csv = buildCsvContent(headers, rows)
  const blob = new Blob([csv], { type: "text/csv;charset=utf-8;" })
  const url = URL.createObjectURL(blob)
  const link = document.createElement("a")
  link.href = url
  link.download = filename
  link.click()
  URL.revokeObjectURL(url)
}
