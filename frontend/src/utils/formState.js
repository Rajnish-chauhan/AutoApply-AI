export function serializeSnapshot(value) {
  return JSON.stringify(value ?? null);
}

export function hasUnsavedChanges(current, savedSnapshot, extraSecrets = {}) {
  if (!current || savedSnapshot === null) return false;
  const hasNewSecrets = Object.values(extraSecrets).some((v) => typeof v === 'string' && v.length > 0);
  return hasNewSecrets || serializeSnapshot(current) !== savedSnapshot;
}
