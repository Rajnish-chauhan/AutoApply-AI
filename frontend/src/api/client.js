import axios from 'axios';

const api = axios.create({
  baseURL: '/api',
  timeout: 180000,
});

export const dashboardApi = {
  getMetrics: () => api.get('/dashboard/metrics').then((r) => r.data),
  getAiStatus: () => api.get('/dashboard/ai-status').then((r) => r.data),
  getLogs: (search = '') => api.get('/dashboard/logs', { params: { search } }).then((r) => r.data),
  clearLogs: () => api.post('/dashboard/logs/clear').then((r) => r.data),
  startBot: () => api.post('/dashboard/bot/start').then((r) => r.data),
  pauseBot: () => api.post('/dashboard/bot/pause').then((r) => r.data),
  stopBot: () => api.post('/dashboard/bot/stop').then((r) => r.data),
};

export const jobsApi = {
  getHistory: () => api.get('/jobs/history').then((r) => r.data),
  getSuggestions: () => api.get('/jobs/suggestions').then((r) => r.data),
  markSuggestionApplied: (id) => api.post(`/jobs/suggestions/${id}/mark-applied`).then((r) => r.data),
  getApprovals: () => api.get('/jobs/approvals').then((r) => r.data),
  approveJob: (id) => api.post(`/jobs/approvals/${id}/approve`).then((r) => r.data),
  applySelected: (jobIds) => api.post('/jobs/apply-selected', { jobIds }).then((r) => r.data),
  rejectJob: (id) => api.post(`/jobs/approvals/${id}/reject`).then((r) => r.data),
  scanStatuses: () => api.post('/jobs/tracker/scan').then((r) => r.data),
  exportCsvUrl: '/api/jobs/export/csv',
  getExportCsvUrl: (status = 'All', q = '') => {
    const params = new URLSearchParams();
    if (status && status !== 'All') params.set('status', status);
    if (q && q.trim()) params.set('q', q.trim());
    const qs = params.toString();
    return qs ? `/api/jobs/export/csv?${qs}` : '/api/jobs/export/csv';
  },
  getExportPdfUrl: (status = 'All', q = '') => {
    const params = new URLSearchParams();
    if (status && status !== 'All') params.set('status', status);
    if (q && q.trim()) params.set('q', q.trim());
    const qs = params.toString();
    return qs ? `/api/jobs/export/pdf?${qs}` : '/api/jobs/export/pdf';
  },
};

export const contactsApi = {
  list: (search = '') => api.get('/contacts', { params: { search } }).then((r) => r.data),
  generatePitch: (id) => api.post(`/contacts/${id}/pitch`).then((r) => r.data),
  getSmtpStatus: () => api.get('/contacts/smtp-status').then((r) => r.data),
  getDrafts: () => api.get('/contacts/drafts').then((r) => r.data),
  saveDraft: (payload) => api.post('/contacts/drafts', payload).then((r) => r.data),
  deleteDraft: (id) => api.delete(`/contacts/drafts/${id}`).then((r) => r.data),
  sendEmail: (payload) => api.post('/contacts/send-email', payload).then((r) => r.data),
  getOutreachLogs: () => api.get('/contacts/outreach-logs').then((r) => r.data),
};

export const aiApi = {
  chat: (message, sessionId = 'default') => api.post('/ai/chat', { message, sessionId }).then((r) => r.data),
  getChatHistory: (sessionId = 'default') => api.get('/ai/chat/history', { params: { sessionId } }).then((r) => r.data),
  clearChatHistory: (sessionId = 'default') =>
    api.delete('/ai/chat/history', { params: { sessionId } }).then((r) => r.data),
  generateCoverLetter: (role, company) => api.post('/ai/cover-letter', { role, company }).then((r) => r.data),
  tailorResume: (jobTitle, companyName, jobDescription = '') =>
    api.post('/ai/tailor-resume', { jobTitle, companyName, jobDescription }).then((r) => r.data),
  scrapePreview: (query, location = 'India', limit = 10) =>
    api.get('/ai/scrape-preview', { params: { query, location, limit } }).then((r) => r.data),
};

export const settingsApi = {
  get: () => api.get('/settings').then((r) => r.data),
  save: (payload) => api.put('/settings', payload).then((r) => r.data),
  getOllamaModels: (baseUrl = '') =>
    api.get('/settings/ollama/models', { params: baseUrl ? { baseUrl } : undefined }).then((r) => r.data),
  testOllamaConnection: (payload) => api.post('/settings/ollama/test', payload).then((r) => r.data),
  testCloudConnection: (payload) => api.post('/settings/cloud/test', payload).then((r) => r.data),
  getLocations: () => api.get('/settings/locations').then((r) => r.data),
};

export const profileApi = {
  get: () => api.get('/profile').then((r) => r.data),
  save: (payload) => api.put('/profile', payload).then((r) => r.data),
  uploadResume: (file) => {
    const formData = new FormData();
    formData.append('file', file);
    return api.post('/profile/resume/upload', formData).then((r) => r.data);
  },
};

export const credentialsApi = {
  get: () => api.get('/credentials').then((r) => r.data),
  save: (payload) => api.put('/credentials', payload).then((r) => r.data),
  testSmtp: (payload) => api.post('/credentials/smtp/test', payload).then((r) => r.data),
};

export default api;
