let mockRules = [];
let filteredRules = [];
let mockModeEnabled = false;
let editingRuleId = null;
let currentFilter = 'all';

async function interceptorResponseJson(response) {
    let data;
    try {
        data = await response.json();
    } catch {
        data = null;
    }
    if (!response.ok) {
        throw new Error(data?.error || data?.message || `Request failed (${response.status})`);
    }
    if (!data || typeof data !== 'object') {
        throw new Error('Invalid Network Interceptor API response');
    }
    return data;
}

function escapeAttribute(text) {
    return String(text ?? '').replace(/[&<>"']/g, char => ({
        '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
    })[char]);
}

// Presets for quick rule creation
const PRESETS = {
    success: { responseCode: 200, responseMessage: 'OK', responseBody: '{"success": true, "data": {}}', delayMs: 0 },
    error: { responseCode: 500, responseMessage: 'Internal Server Error', responseBody: '{"error": "Server error", "message": "Something went wrong"}', delayMs: 0 },
    notfound: { responseCode: 404, responseMessage: 'Not Found', responseBody: '{"error": "Not found", "message": "Resource not found"}', delayMs: 0 },
    unauthorized: { responseCode: 401, responseMessage: 'Unauthorized', responseBody: '{"error": "Unauthorized", "message": "Invalid or missing authentication"}', delayMs: 0 },
    slow: { responseCode: 200, responseMessage: 'OK', responseBody: '{"success": true}', delayMs: 3000 },
    timeout: { responseCode: 200, responseMessage: 'OK', responseBody: '{"success": true}', delayMs: 30000 }
};

async function fetchMockRules() {
    try {
        showLoading('Loading mock rules...');
        const response = await fetch('/api/interceptor/rules');
        const rules = await interceptorResponseJson(response);
        if (!Array.isArray(rules)) throw new Error('Invalid rules response');
        mockRules = rules;
        await loadInterceptorStatus();
        updateStats();
        applyFilter(currentFilter);
    } catch (error) {
        console.error('Error loading mock rules:', error);
        showEmpty('Failed to load rules', error.message);
    }
}

async function loadInterceptorStatus() {
    try {
        const response = await fetch('/api/interceptor/status');
        const data = await interceptorResponseJson(response);
        mockModeEnabled = data.mockModeEnabled;
        updateMockModeUI();
    } catch (error) {
        console.error('Error loading status:', error);
        showToast('Failed to load mock mode status', true);
    }
}

function updateMockModeUI() {
    const statusBadge = document.getElementById('mockModeStatusBadge');
    const statusText = document.getElementById('mockModeStatusText');
    const btn = document.getElementById('toggleMockModeBtn');

    if (mockModeEnabled) {
        statusBadge.className = 'ni-status enabled';
        statusText.textContent = 'ENABLED';
        btn.textContent = 'Disable Mock Mode';
        btn.className = 'ni-btn toggle-on';
    } else {
        statusBadge.className = 'ni-status disabled';
        statusText.textContent = 'DISABLED';
        btn.textContent = 'Enable Mock Mode';
        btn.className = 'ni-btn toggle-off';
    }
}

function updateStats() {
    const total = mockRules.length;
    const active = mockRules.filter(r => r.enabled).length;
    const inactive = total - active;
    const regex = mockRules.filter(r => r.isRegex).length;

    document.getElementById('totalRules').textContent = total;
    document.getElementById('activeRules').textContent = active;
    document.getElementById('inactiveRules').textContent = inactive;
    document.getElementById('regexRules').textContent = regex;

    document.getElementById('filterAllCount').textContent = total;
    document.getElementById('filterActiveCount').textContent = active;
    document.getElementById('filterInactiveCount').textContent = inactive;
    document.getElementById('filterRegexCount').textContent = regex;
}

function applyFilter(filter) {
    currentFilter = filter;
    const searchTerm = document.getElementById('ruleSearch').value.toLowerCase().trim();

    document.querySelectorAll('.ni-filter-chip').forEach(chip => {
        chip.classList.toggle('active', chip.dataset.filter === filter);
    });

    filteredRules = mockRules.filter(r => {
        if (filter === 'active' && !r.enabled) return false;
        if (filter === 'inactive' && r.enabled) return false;
        if (filter === 'regex' && !r.isRegex) return false;

        if (searchTerm) {
            return r.name.toLowerCase().includes(searchTerm) ||
                   r.urlPattern.toLowerCase().includes(searchTerm);
        }
        return true;
    });

    document.getElementById('showingCount').textContent = filteredRules.length;
    renderRules();
}

function renderRules() {
    const container = document.getElementById('rulesContainer');

    if (filteredRules.length === 0) {
        container.innerHTML = `
            <div class="ni-empty">
                <div class="icon">📭</div>
                <h3>No mock rules found</h3>
                <p>Create a new rule to start intercepting requests</p>
            </div>
        `;
        return;
    }

    container.innerHTML = filteredRules.map(buildRuleCard).join('');
}

function buildRuleCard(rule) {
    const statusClass = getStatusClass(rule.responseCode);
    return `
        <div class="ni-rule-card ${rule.enabled ? '' : 'disabled'}">
            <div class="ni-rule-header">
                <div class="ni-rule-info">
                    <div class="ni-rule-title">
                        ${escapeHtml(rule.name)}
                        <span class="ni-badge ${rule.enabled ? 'enabled' : 'disabled'}">
                            ${rule.enabled ? 'ACTIVE' : 'INACTIVE'}
                        </span>
                    </div>
                    <div class="ni-rule-badges">
                        <span class="ni-badge ${rule.method === 'ANY' ? 'method-any' : 'method'}">${escapeHtml(rule.method)}</span>
                        <span class="ni-badge ${statusClass}">${rule.responseCode}</span>
                        ${rule.isRegex ? '<span class="ni-badge regex">REGEX</span>' : ''}
                        ${rule.delayMs > 0 ? `<span class="ni-badge delay">⏱️ ${rule.delayMs}ms</span>` : ''}
                    </div>
                </div>
                <div class="ni-rule-actions">
                    <label class="ni-toggle">
                        <input type="checkbox" ${rule.enabled ? 'checked' : ''} 
                               data-rule-toggle data-rule-id="${escapeAttribute(rule.id)}">
                        <span class="ni-toggle-slider"></span>
                    </label>
                    <button class="ni-action-btn" data-rule-action="edit" data-rule-id="${escapeAttribute(rule.id)}">✏️ Edit</button>
                    <button class="ni-action-btn danger" data-rule-action="delete" data-rule-id="${escapeAttribute(rule.id)}">🗑️</button>
                </div>
            </div>
            <div class="ni-rule-details">
                <div class="ni-detail-box">
                    <div class="ni-detail-label">URL Pattern</div>
                    <div class="ni-detail-value">${escapeHtml(rule.urlPattern)}</div>
                </div>
                ${rule.responseBody ? `
                <div class="ni-detail-box">
                    <div class="ni-detail-label">Response Preview</div>
                    <div class="ni-detail-value preview">${escapeHtml(rule.responseBody.substring(0, 300))}${rule.responseBody.length > 300 ? '...' : ''}</div>
                </div>
                ` : ''}
            </div>
        </div>
    `;
}

function getStatusClass(code) {
    if (code >= 200 && code < 300) return 'status-2xx';
    if (code >= 400 && code < 500) return 'status-4xx';
    if (code >= 500) return 'status-5xx';
    return '';
}

async function toggleMockMode() {
    try {
        const formData = new FormData();
        formData.append('enabled', (!mockModeEnabled).toString());

        const response = await fetch('/api/interceptor/toggle', {
            method: 'POST',
            body: formData
        });

        const result = await interceptorResponseJson(response);
        if (result.success) {
            mockModeEnabled = result.mockModeEnabled;
            updateMockModeUI();
            showToast(mockModeEnabled ? '✓ Mock Mode ENABLED' : '✗ Mock Mode DISABLED');
        } else showToast(result.error || 'Failed to toggle mock mode', true);
    } catch (error) {
        console.error('Error toggling mock mode:', error);
        showToast('Error toggling mock mode', true);
    }
}

function openRuleEditor(ruleId = null) {
    editingRuleId = ruleId;
    const modal = document.getElementById('ruleEditorModal');
    const form = document.getElementById('ruleForm');
    const title = document.getElementById('modalTitle');

    if (ruleId) {
        const rule = mockRules.find(r => r.id === ruleId);
        if (rule) {
            title.innerHTML = '✏️ Edit Mock Rule';
            document.getElementById('ruleName').value = rule.name;
            document.getElementById('ruleMethod').value = rule.method;
            document.getElementById('ruleUrlPattern').value = rule.urlPattern;
            document.getElementById('ruleIsRegex').checked = rule.isRegex;
            document.getElementById('ruleResponseCode').value = rule.responseCode;
            document.getElementById('ruleResponseMessage').value = rule.responseMessage || 'OK';
            document.getElementById('ruleResponseHeaders').value = JSON.stringify(rule.responseHeaders || {}, null, 2);
            document.getElementById('ruleResponseBody').value = rule.responseBody || '';
            document.getElementById('ruleDelayMs').value = rule.delayMs || 0;
        }
    } else {
        title.innerHTML = '✨ Create Mock Rule';
        form.reset();
        document.getElementById('ruleResponseHeaders').value = '{"Content-Type": "application/json"}';
        document.getElementById('ruleResponseCode').value = '200';
        document.getElementById('ruleDelayMs').value = '0';
    }

    modal.classList.add('open');
}

function closeRuleEditor() {
    document.getElementById('ruleEditorModal').classList.remove('open');
    editingRuleId = null;
}

function applyPreset(preset) {
    const p = PRESETS[preset];
    if (!p) return;

    document.getElementById('ruleResponseCode').value = p.responseCode;
    document.getElementById('ruleResponseMessage').value = p.responseMessage;
    document.getElementById('ruleResponseBody').value = p.responseBody;
    document.getElementById('ruleDelayMs').value = p.delayMs;

    showToast('Preset applied: ' + preset);
}

async function saveRule() {
    const form = document.getElementById('ruleForm');
    const formData = new FormData(form);
    formData.set('enabled', 'true');

    try {
        const url = editingRuleId 
            ? `/api/interceptor/rule/${encodeURIComponent(editingRuleId)}`
            : '/api/interceptor/rule';
        const method = editingRuleId ? 'PUT' : 'POST';

        const response = await fetch(url, { method, body: formData });
        const result = await interceptorResponseJson(response);

        if (result.success) {
            showToast(editingRuleId ? 'Rule updated!' : 'Rule created!');
            closeRuleEditor();
            await fetchMockRules();
        } else showToast(result.error || 'Failed to save rule', true);
    } catch (error) {
        console.error('Error saving rule:', error);
        showToast(error.message || 'Error saving rule', true);
    }
}

async function deleteRule(ruleId) {
    if (!confirm('Delete this mock rule?')) return;

    try {
        const response = await fetch(`/api/interceptor/rule/${encodeURIComponent(ruleId)}`, { method: 'DELETE' });
        const result = await interceptorResponseJson(response);
        if (result.success) {
            showToast('Rule deleted!');
            await fetchMockRules();
        } else showToast(result.error || 'Failed to delete rule', true);
    } catch (error) {
        console.error('Error deleting rule:', error);
        showToast(error.message || 'Error deleting rule', true);
    }
}

async function toggleRuleStatus(ruleId, enabled) {
    try {
        const formData = new FormData();
        formData.append('enabled', enabled.toString());

        const response = await fetch(`/api/interceptor/rule/${encodeURIComponent(ruleId)}/toggle`, {
            method: 'POST',
            body: formData
        });

        const result = await interceptorResponseJson(response);
        if (result.success) {
            showToast(enabled ? 'Rule enabled!' : 'Rule disabled!');
            await fetchMockRules();
        } else showToast(result.error || 'Failed to update rule', true);
    } catch (error) {
        console.error('Error toggling rule:', error);
        showToast(error.message || 'Error toggling rule', true);
    }
}

async function clearAllRules() {
    if (!confirm('Delete ALL mock rules? This cannot be undone.')) return;

    try {
        const response = await fetch('/api/interceptor/rules/clear', { method: 'POST' });
        const result = await interceptorResponseJson(response);
        if (result.success) {
            showToast('All rules cleared!');
            await fetchMockRules();
        } else showToast(result.error || 'Failed to clear rules', true);
    } catch (error) {
        console.error('Error clearing rules:', error);
        showToast(error.message || 'Error clearing rules', true);
    }
}

function exportRules() {
    if (mockRules.length === 0) {
        showToast('No rules to export', true);
        return;
    }

    const blob = new Blob([JSON.stringify(mockRules, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'mock_rules_' + Date.now() + '.json';
    a.click();
    showToast('Exported ' + mockRules.length + ' rules');
}

function importRules() {
    document.getElementById('importFileInput').click();
}

async function handleImportFile(event) {
    const file = event.target.files[0];
    if (!file) return;

    try {
        const text = await file.text();
        const rules = JSON.parse(text);

        if (!Array.isArray(rules)) {
            showToast('Invalid file: expected a JSON array of rules', true);
            event.target.value = '';
            return;
        }

        showToast('Importing ' + rules.length + ' rules...');

        const response = await fetch('/api/interceptor/rules/import', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(rules)
        });

        const result = await interceptorResponseJson(response);
        if (result.success) {
            showToast('✓ Imported ' + result.count + ' rules successfully!');
            await fetchMockRules();
        } else {
            showToast('Import failed: ' + (result.error || 'Unknown error'), true);
        }
    } catch (error) {
        console.error('Error importing rules:', error);
        showToast('Error: ' + error.message, true);
    }

    // Reset input so the same file can be imported again
    event.target.value = '';
}

function editRule(ruleId) {
    openRuleEditor(ruleId);
}

function showLoading(message) {
    document.getElementById('rulesContainer').innerHTML = `
        <div class="ni-empty">
            <div class="icon">⏳</div>
            <h3>${escapeHtml(message)}</h3>
        </div>
    `;
}

function showEmpty(title, message) {
    document.getElementById('rulesContainer').innerHTML = `
        <div class="ni-empty">
            <div class="icon">❌</div>
            <h3>${escapeHtml(title)}</h3>
            <p>${escapeHtml(message || '')}</p>
        </div>
    `;
}

function escapeHtml(text) {
    if (!text) return '';
    const div = document.createElement('div');
    div.textContent = String(text);
    return div.innerHTML;
}

function debounce(func, wait) {
    let timeout;
    return function(...args) {
        clearTimeout(timeout);
        timeout = setTimeout(() => func(...args), wait);
    };
}

function showToast(message, isError = false) {
    const existing = document.querySelector('.ni-toast');
    if (existing) existing.remove();

    const toast = document.createElement('div');
    toast.className = 'ni-toast' + (isError ? ' error' : '');
    toast.textContent = message;
    document.body.appendChild(toast);

    setTimeout(() => {
        toast.style.opacity = '0';
        toast.style.transform = 'translateY(20px)';
        toast.style.transition = 'all 0.3s';
        setTimeout(() => toast.remove(), 300);
    }, 2500);
}

// Event Listeners
document.getElementById('toggleMockModeBtn').addEventListener('click', toggleMockMode);
document.getElementById('createRuleBtn').addEventListener('click', () => openRuleEditor());
document.getElementById('clearAllRulesBtn').addEventListener('click', clearAllRules);
document.getElementById('closeModalBtn').addEventListener('click', closeRuleEditor);
document.getElementById('cancelRuleBtn').addEventListener('click', closeRuleEditor);
document.getElementById('saveRuleBtn').addEventListener('click', saveRule);
document.getElementById('refreshRulesBtn').addEventListener('click', fetchMockRules);
document.getElementById('exportRulesBtn').addEventListener('click', exportRules);
document.getElementById('importRulesBtn').addEventListener('click', importRules);

document.getElementById('rulesContainer').addEventListener('change', event => {
    const toggle = event.target.closest('[data-rule-toggle]');
    if (toggle) toggleRuleStatus(toggle.dataset.ruleId, toggle.checked);
});
document.getElementById('rulesContainer').addEventListener('click', event => {
    const action = event.target.closest('[data-rule-action]');
    if (!action) return;
    if (action.dataset.ruleAction === 'edit') editRule(action.dataset.ruleId);
    if (action.dataset.ruleAction === 'delete') deleteRule(action.dataset.ruleId);
});

// Tab switching
document.querySelectorAll('.ni-tab').forEach(tab => {
    tab.addEventListener('click', () => switchTab(tab.dataset.tab));
});

// History event listeners
document.getElementById('refreshHistoryBtn').addEventListener('click', fetchHistory);
document.getElementById('toggleRecordingBtn').addEventListener('click', toggleHistoryRecording);
document.getElementById('clearHistoryBtn').addEventListener('click', clearHistory);
document.getElementById('closeHistoryDetailBtn').addEventListener('click', closeHistoryDetail);
document.getElementById('historyMethodFilter').addEventListener('change', fetchHistory);
document.getElementById('historySearch').addEventListener('input', debounce(fetchHistory, 300));
document.getElementById('historyTableBody').addEventListener('click', event => {
    const row = event.target.closest('[data-history-id]');
    if (row) showHistoryDetail(row.dataset.historyId);
});

document.querySelectorAll('.ni-filter-chip').forEach(chip => {
    chip.addEventListener('click', () => applyFilter(chip.dataset.filter));
});

document.getElementById('ruleSearch').addEventListener('input', debounce(() => {
    applyFilter(currentFilter);
}, 300));

document.getElementById('clearSearchBtn').addEventListener('click', () => {
    document.getElementById('ruleSearch').value = '';
    applyFilter('all');
});

document.querySelectorAll('.ni-preset-btn').forEach(btn => {
    btn.addEventListener('click', () => applyPreset(btn.dataset.preset));
});

document.getElementById('clearResponseBodyBtn').addEventListener('click', () => {
    document.getElementById('ruleResponseBody').value = '';
    showToast('Response body cleared');
});

// Close modal on overlay click
document.getElementById('ruleEditorModal').addEventListener('click', (e) => {
    if (e.target.id === 'ruleEditorModal') closeRuleEditor();
});

// Close history detail on overlay click
document.getElementById('historyDetailOverlay').addEventListener('click', (e) => {
    if (e.target.id === 'historyDetailOverlay') closeHistoryDetail();
});

// ─── TAB SWITCHING ───
function switchTab(tabName) {
    document.querySelectorAll('.ni-tab').forEach(t => {
        t.classList.toggle('active', t.dataset.tab === tabName);
    });
    document.querySelectorAll('.ni-tab-panel').forEach(p => {
        p.classList.toggle('active', p.id === 'panel' + tabName.charAt(0).toUpperCase() + tabName.slice(1));
    });
    if (tabName === 'history') {
        fetchHistory();
    }
}

// ─── HISTORY FUNCTIONS ───
let historyEntries = [];
let historyRecordingEnabled = true;

async function fetchHistory() {
    try {
        const methodFilter = document.getElementById('historyMethodFilter').value;
        const search = document.getElementById('historySearch').value;
        let url = '/api/interceptor/history';
        const params = [];
        if (methodFilter) params.push('method=' + encodeURIComponent(methodFilter));
        if (search) params.push('search=' + encodeURIComponent(search));
        if (params.length > 0) url += '?' + params.join('&');

        const response = await fetch(url);
        const entries = await interceptorResponseJson(response);
        if (!Array.isArray(entries)) throw new Error('Invalid history response');
        historyEntries = entries;
        renderHistory();
        await fetchHistoryStats();
    } catch (error) {
        console.error('Error loading history:', error);
        showToast(error.message || 'Error loading history', true);
        document.getElementById('historyTableBody').innerHTML = `
            <tr><td colspan="6" style="text-align:center;padding:40px;color:#666;">
                Failed to load history
            </td></tr>
        `;
    }
}

async function fetchHistoryStats() {
    try {
        const response = await fetch('/api/interceptor/history/stats');
        const stats = await interceptorResponseJson(response);
        historyRecordingEnabled = stats.recordingEnabled;

        document.getElementById('historyTotalCount').textContent = stats.totalCount;
        document.getElementById('tabHistoryBadge').textContent = stats.totalCount;
        document.getElementById('historyGetCount').textContent = stats.methodCounts.GET || 0;
        document.getElementById('historyPostCount').textContent = stats.methodCounts.POST || 0;
        const other = (stats.methodCounts.PUT || 0) + (stats.methodCounts.DELETE || 0) + (stats.methodCounts.PATCH || 0) + (stats.methodCounts.ANY || 0);
        document.getElementById('historyOtherCount').textContent = other;

        const recBtn = document.getElementById('toggleRecordingBtn');
        if (historyRecordingEnabled) {
            recBtn.textContent = '⏺️ Recording';
            recBtn.className = 'ni-btn toggle-on';
        } else {
            recBtn.textContent = '⏸️ Paused';
            recBtn.className = 'ni-btn toggle-off';
        }
    } catch (error) {
        console.error('Error loading history stats:', error);
        showToast(error.message || 'Error loading history statistics', true);
    }
}

function renderHistory() {
    const tbody = document.getElementById('historyTableBody');
    if (historyEntries.length === 0) {
        tbody.innerHTML = `
            <tr><td colspan="6" style="text-align:center;padding:40px;color:#666;">
                No interception history yet. Enable mock mode and trigger some API calls.
            </td></tr>
        `;
        return;
    }

    tbody.innerHTML = historyEntries.map(entry => {
        const codeClass = entry.responseCode >= 200 && entry.responseCode < 300 ? 'code-2xx' :
                          entry.responseCode >= 400 && entry.responseCode < 500 ? 'code-4xx' : 'code-5xx';
        return `
            <tr style="cursor:pointer;" data-history-id="${escapeAttribute(entry.id)}">
                <td class="time-cell">${escapeHtml(entry.formattedTime)}</td>
                <td class="method-cell ${entry.method.toUpperCase()}">${escapeHtml(entry.method)}</td>
                <td class="url-cell">
                    <div>${escapeHtml(entry.path)}</div>
                    <div class="host">${escapeHtml(entry.host)}</div>
                </td>
                <td class="rule-cell">
                    <div class="rule-name">${escapeHtml(entry.ruleName)}</div>
                    <div class="rule-id">${escapeHtml(entry.ruleId.substring(0, 8))}...</div>
                </td>
                <td class="code-cell ${codeClass}">${entry.responseCode}</td>
                <td class="duration-cell">${entry.durationMs}ms</td>
            </tr>
        `;
    }).join('');
}

async function showHistoryDetail(entryId) {
    try {
        const response = await fetch('/api/interceptor/history/' + encodeURIComponent(entryId));
        const entry = await interceptorResponseJson(response);
        if (entry.error) {
            showToast(entry.error, true);
            return;
        }

        document.getElementById('historyDetailTitle').textContent = 'Hit: ' + entry.method + ' ' + entry.path;

        const reqHeaders = Object.entries(entry.requestHeaders || {}).map(([k, v]) => k + ': ' + v).join('\n') || 'None';
        const respHeaders = Object.entries(entry.responseHeaders || {}).map(([k, v]) => k + ': ' + v).join('\n') || 'None';

        document.getElementById('historyDetailBody').innerHTML = `
            <div class="ni-history-detail-meta">
                <div class="ni-history-detail-meta-item">
                    <div class="label">Time</div>
                    <div class="value">${escapeHtml(entry.formattedDate)}</div>
                </div>
                <div class="ni-history-detail-meta-item">
                    <div class="label">Method</div>
                    <div class="value">${escapeHtml(entry.method)}</div>
                </div>
                <div class="ni-history-detail-meta-item">
                    <div class="label">URL</div>
                    <div class="value" style="word-break:break-all;">${escapeHtml(entry.url)}</div>
                </div>
                <div class="ni-history-detail-meta-item">
                    <div class="label">Rule</div>
                    <div class="value" style="color:#4CAF50;">${escapeHtml(entry.ruleName)}</div>
                </div>
                <div class="ni-history-detail-meta-item">
                    <div class="label">Response Code</div>
                    <div class="value">${entry.responseCode} ${escapeHtml(entry.responseMessage)}</div>
                </div>
                <div class="ni-history-detail-meta-item">
                    <div class="label">Duration</div>
                    <div class="value">${entry.durationMs}ms</div>
                </div>
            </div>
            <div class="ni-history-detail-section">
                <h3>Request Headers</h3>
                <div class="ni-history-detail-box">${escapeHtml(reqHeaders)}</div>
            </div>
            ${entry.requestBody ? `
            <div class="ni-history-detail-section">
                <h3>Request Body</h3>
                <div class="ni-history-detail-box">${escapeHtml(entry.requestBody)}</div>
            </div>
            ` : ''}
            <div class="ni-history-detail-section">
                <h3>Response Headers</h3>
                <div class="ni-history-detail-box">${escapeHtml(respHeaders)}</div>
            </div>
            <div class="ni-history-detail-section">
                <h3>Response Body</h3>
                <div class="ni-history-detail-box">${escapeHtml(entry.responseBody || 'Empty')}</div>
            </div>
        `;
        document.getElementById('historyDetailOverlay').classList.add('open');
    } catch (error) {
        console.error('Error loading history detail:', error);
        showToast(error.message || 'Error loading history details', true);
    }
}

function closeHistoryDetail() {
    document.getElementById('historyDetailOverlay').classList.remove('open');
}

async function toggleHistoryRecording() {
    try {
        const formData = new FormData();
        formData.append('enabled', (!historyRecordingEnabled).toString());
        const response = await fetch('/api/interceptor/history/recording', {
            method: 'POST',
            body: formData
        });
        const result = await interceptorResponseJson(response);
        if (result.success) {
            historyRecordingEnabled = result.recordingEnabled;
            await fetchHistoryStats();
            showToast(historyRecordingEnabled ? 'Recording enabled' : 'Recording paused');
        } else showToast(result.error || 'Failed to update recording', true);
    } catch (error) {
        console.error('Error toggling recording:', error);
        showToast(error.message || 'Error toggling recording', true);
    }
}

async function clearHistory() {
    if (!confirm('Clear all interception history? This cannot be undone.')) return;
    try {
        const response = await fetch('/api/interceptor/history/clear', { method: 'POST' });
        const result = await interceptorResponseJson(response);
        if (result.success) {
            showToast('History cleared!');
            await fetchHistory();
        } else showToast(result.error || 'Failed to clear history', true);
    } catch (error) {
        console.error('Error clearing history:', error);
        showToast(error.message || 'Error clearing history', true);
    }
}

// Check for URL parameters to auto-open create rule modal
function checkUrlParamsForCreateRule() {
    const urlParams = new URLSearchParams(window.location.search);
    if (urlParams.get('createRule') === 'true') {
        const method = urlParams.get('method') || 'GET';
        const urlPattern = urlParams.get('urlPattern') || '';
        const responseCode = urlParams.get('responseCode') || '200';
        const responseBody = urlParams.get('responseBody') || '';

        // Wait a bit for the page to fully load, then open the modal
        setTimeout(() => {
            openRuleEditor();

            // Prefill the form - use urlPattern as rule name
            document.getElementById('ruleName').value = urlPattern || 'Mock Request';
            document.getElementById('ruleMethod').value = method;
            document.getElementById('ruleUrlPattern').value = urlPattern;
            document.getElementById('ruleResponseCode').value = responseCode;
            document.getElementById('ruleResponseMessage').value = responseCode >= 200 && responseCode < 300 ? 'OK' : 'Error';
            document.getElementById('ruleResponseBody').value = responseBody;

            // Clear the URL params without refreshing
            window.history.replaceState({}, document.title, window.location.pathname);
        }, 500);
    }
}

// Initial load
fetchMockRules().then(() => {
    checkUrlParamsForCreateRule();
});
