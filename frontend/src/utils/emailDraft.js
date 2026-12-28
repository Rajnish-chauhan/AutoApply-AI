export function splitEmailSubjectAndBody(rawText, fallbackSubject = '') {
  const normalized = String(rawText || '').replace(/\r\n/g, '\n').trim();
  if (!normalized) {
    return { subject: fallbackSubject, body: '' };
  }

  const lines = normalized.split('\n');
  const firstLine = lines[0].trim();
  const subjectMatch = firstLine.match(/^Subject:\s*(.+)$/i);
  if (subjectMatch) {
    const extractedSubject = subjectMatch[1].trim();
    const restBody = lines.slice(1).join('\n').replace(/^\n+/, '').trim();
    return {
      subject: extractedSubject || fallbackSubject,
      body: restBody,
    };
  }

  return {
    subject: fallbackSubject,
    body: normalized,
  };
}
