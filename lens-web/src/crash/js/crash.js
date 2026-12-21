let crashes = [];
let filteredCrashes = [];
let expandedCrashes = new Set();
let allExpanded = false;

async function loadCrashes() {
    try {
        showLoading();

        const response = await fetch('/api/crash/list');
        const data = await response.json();
        if (!response.ok) throw new Error(data.error || 'Failed to load crashes');
        crashes = data;

        updateStats();
        applyFilter();
    } catch (error) {
        console.error('Error loading crashes:', error);
        showEmpty('⚠️', 'Error Loading', error.message);
    }
}

function updateStats() {
    const total = crashes.length;

    // Count today's crashes
    const today = new Date().toDateString();
    const todayCount = crashes.filter(c => {
        try {
            return new Date(Number(c.timestamp)).toDateString() === today;
        } catch(e) {
            return false;
        }
    }).length;

    // Count unique exception types
    const types = new Set(crashes.map(c => extractExceptionType(c.log)));

    document.getElementById('totalCrashes').textContent = total;
    document.getElementById('todayCrashes').textContent = todayCount;
    document.getElementById('uniqueExceptions').textContent = types.size;
}

function extractExceptionType(log) {
    if (!log) return 'Unknown';
    const lines = log.split('\n');
    for (const line of lines) {
        const match = line.match(/([a-zA-Z]+\.)*([A-Z][a-zA-Z]*Exception|[A-Z][a-zA-Z]*Error)/);
        if (match) return match[0].split('.').pop();
    }
    return 'Unknown';
}

function extractFirstLine(log) {
    if (!log) return 'No details';
    const lines = log.split('\n');
    return lines[0] || 'No details';
}

function applyFilter() {
    const searchTerm = document.getElementById('searchInput').value.toLowerCase().trim();

    filteredCrashes = crashes.filter(c => {
        if (!searchTerm) return true;
        return c.log.toLowerCase().includes(searchTerm);
    });

    document.getElementById('showingCount').textContent = filteredCrashes.length;
    displayCrashes();
}

function displayCrashes() {
    const container = document.getElementById('crashContainer');

    if (filteredCrashes.length === 0) {
        showEmpty('🎉', 'No Crash Logs', crashes.length === 0 ? 'Your app is running smoothly!' : 'No crashes match your search');
        return;
    }

    const html = filteredCrashes.map((crash, index) => {
        const isExpanded = expandedCrashes.has(index);
        const exceptionType = extractExceptionType(crash.log);
        const firstLine = extractFirstLine(crash.log);
        const formattedLog = formatStacktrace(crash.log);

        return `
            <div class="cr-item" data-index="${index}">
                <div class="cr-item-header" onclick="toggleCrash(${index})">
                    <div class="cr-item-info">
                        <div class="cr-item-title">
                            <span>💥</span>
                            ${escapeHtml(exceptionType)}
                        </div>
                        <div class="cr-item-preview">${escapeHtml(firstLine)}</div>
                        <div class="cr-item-meta">
                            <span class="cr-item-time">🕒 ${crash.formattedTime || 'Unknown time'}</span>
                            <span class="cr-item-badge">CRASH</span>
                        </div>
                    </div>
                    <div class="cr-item-actions" onclick="event.stopPropagation()">
                        <button class="cr-action-btn" onclick="copyStacktrace(${index})" title="Copy">📋</button>
                        <button class="cr-action-btn" onclick="shareStacktrace(${index})" title="Share">📤</button>
                    </div>
                </div>
                <div class="cr-item-details ${isExpanded ? 'expanded' : ''}" id="details-${index}">
                    <pre class="cr-stacktrace">${formattedLog}</pre>
                    <div class="cr-detail-actions">
                        <button class="cr-btn" onclick="copyStacktrace(${index})">📋 Copy Full Log</button>
                        <button class="cr-btn" onclick="downloadCrash(${index})">💾 Download</button>
                        <button class="cr-btn" onclick="searchOnline(${index})">🔍 Search Online</button>
                    </div>
                </div>
            </div>
        `;
    }).join('');

    container.innerHTML = html;
}

function formatStacktrace(log) {
    if (!log) return '';
    return escapeHtml(log)
        .replace(/(at\s+[\w.$]+\([\w.]+:\d+\))/g, '<span class="at-line">$1</span>')
        .replace(/([a-zA-Z.]+Exception|[a-zA-Z.]+Error):/g, '<span class="exception">$1:</span>')
        .replace(/(Caused by:)/g, '<span class="caused-by">$1</span>');
}

function toggleCrash(index) {
    if (expandedCrashes.has(index)) {
        expandedCrashes.delete(index);
    } else {
        expandedCrashes.add(index);
    }

    const details = document.getElementById('details-' + index);
    if (details) {
        details.classList.toggle('expanded');
    }
}

function toggleExpandAll() {
    allExpanded = !allExpanded;
    const btn = document.getElementById('expandAllBtn');

    if (allExpanded) {
        filteredCrashes.forEach((_, idx) => expandedCrashes.add(idx));
        btn.textContent = '📕 Collapse All';
    } else {
        expandedCrashes.clear();
        btn.textContent = '📖 Expand All';
    }

    displayCrashes();
}

function copyStacktrace(index) {
    const crash = filteredCrashes[index];
    navigator.clipboard.writeText(crash.log)
        .then(() => showToast('Copied to clipboard!'))
        .catch(() => showToast('Failed to copy', true));
}

function shareStacktrace(index) {
    const crash = filteredCrashes[index];
    const exceptionType = extractExceptionType(crash.log);
    const text = `Crash: ${exceptionType}\nTime: ${crash.formattedTime}\n\n${crash.log}`;

    if (navigator.share) {
        navigator.share({
            title: 'Crash Log - ' + exceptionType,
            text: text
        }).catch(() => {});
    } else {
        copyStacktrace(index);
    }
}

function downloadCrash(index) {
    const crash = filteredCrashes[index];
    const exceptionType = extractExceptionType(crash.log);
    const blob = new Blob([crash.log], { type: 'text/plain' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `crash_${exceptionType}_${Date.now()}.txt`;
    a.click();
    showToast('Downloaded!');
}

function searchOnline(index) {
    const crash = filteredCrashes[index];
    const firstLine = extractFirstLine(crash.log);
    const query = encodeURIComponent(firstLine);
    window.open('https://stackoverflow.com/search?q=' + query, '_blank');
}

function exportAllCrashes() {
    if (crashes.length === 0) {
        showToast('No crashes to export', true);
        return;
    }

    const data = crashes.map(c => ({
        time: c.formattedTime,
        type: extractExceptionType(c.log),
        log: c.log
    }));

    const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = 'crash_logs_' + Date.now() + '.json';
    a.click();
    showToast('Exported ' + crashes.length + ' crashes');
}

async function clearAllCrashes() {
    if (!confirm('Delete ALL crash logs? This cannot be undone.')) return;

    try {
        const response = await fetch('/api/crash/clear', { method: 'POST' });
        let result;
        try {
            result = await response.json();
        } catch (_) {
            throw new Error('Invalid JSON response (HTTP ' + response.status + ')');
        }
        if (!response.ok) {
            showToast(result && result.error || 'HTTP ' + response.status, true);
            return;
        }

        if (result.success) {
            expandedCrashes.clear();
            showToast('All crashes cleared!');
            loadCrashes();
        } else {
            showToast(result.error || `Failed to delete ${result.failedCount || 'some'} crash logs`, true);
        }
    } catch (error) {
        console.error('Error clearing crashes:', error);
        showToast('Error clearing crashes', true);
    }
}

function showLoading() {
    document.getElementById('crashContainer').innerHTML = `
        <div class="cr-empty">
            <div class="icon">⏳</div>
            <h3>Loading...</h3>
        </div>
    `;
}

function showEmpty(icon, title, message) {
    document.getElementById('crashContainer').innerHTML = `
        <div class="cr-empty">
            <div class="icon">${icon}</div>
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
    const existing = document.querySelector('.cr-toast');
    if (existing) existing.remove();

    const toast = document.createElement('div');
    toast.className = 'cr-toast' + (isError ? ' error' : '');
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
document.getElementById('refreshBtn').addEventListener('click', loadCrashes);
document.getElementById('exportBtn').addEventListener('click', exportAllCrashes);
document.getElementById('expandAllBtn').addEventListener('click', toggleExpandAll);
document.getElementById('clearAllBtn').addEventListener('click', clearAllCrashes);

document.getElementById('searchInput').addEventListener('input', debounce(applyFilter, 300));

document.getElementById('clearSearchBtn').addEventListener('click', () => {
    document.getElementById('searchInput').value = '';
    applyFilter();
});

// Initial load
loadCrashes();
