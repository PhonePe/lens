// ── Log Viewer — Real-time logcat with saved sessions (tabs) ──

let allEntries = [], lastSeenId = 0;
let activeLevel = 'all', activeTag = '', searchQuery = '';
let autoScrollEnabled = true, refreshTimer = null, currentState = 'IDLE';

// ─── Tabs / Sessions ─────────────────────────────────────────────────────
let activeTab = 'live';              // 'live' or a session ID
let sessionCache = {};               // id → {name, entries, ...}
let savedSessionsList = [];          // metadata list from server

// Per-tab filter state: tabId → {level, tag, search}
let tabFilters = { 'live': { level: 'all', tag: '', search: '' } };

window.addEventListener('DOMContentLoaded', function () {
    checkStatus();
    loadNewEntries();
    loadSavedSessions();
    startPolling();
    document.getElementById('tabBar').addEventListener('click', handleTabClick);
    renderTabs();
    renderLogs();
});

async function requestOk(url, options) {
    const response = await fetch(url, options);
    if (!response.ok) throw new Error('HTTP ' + response.status);
    return response;
}

async function requestJson(url, options) {
    const response = await requestOk(url, options);
    try {
        return await response.json();
    } catch (_) {
        throw new Error('Invalid JSON response (HTTP ' + response.status + ')');
    }
}

function reportActionError(error) {
    console.error('Log Viewer action failed:', error);
    alert('Log Viewer request failed: ' + error.message);
}

// ─── Capture Controls ────────────────────────────────────────────────────

async function startCapture() {
    try {
        await requestOk('/api/logs/start', { method: 'POST' });
        await checkStatus();
    } catch (error) { reportActionError(error); }
}

async function stopCapture() {
    try {
        await requestOk('/api/logs/stop', { method: 'POST' });
        await checkStatus();
    } catch (error) { reportActionError(error); }
}

async function pauseCapture() {
    try {
        if (currentState === 'CAPTURING') {
            await requestOk('/api/logs/pause', { method: 'POST' });
        } else if (currentState === 'PAUSED') {
            await requestOk('/api/logs/resume', { method: 'POST' });
        }
        await checkStatus();
    } catch (error) {
        reportActionError(error);
    }
}

async function clearLogs() {
    try {
        await requestOk('/api/logs/clear', { method: 'POST' });
        allEntries = []; lastSeenId = 0;
        renderLogs();
        await checkStatus();
    } catch (error) { reportActionError(error); }
}

function downloadLogs() {
    window.open('/api/logs/export', '_blank');
}

// ─── Save Session ────────────────────────────────────────────────────────

async function saveSession() {
    var name = prompt('Save logs as:', 'Session ' + new Date().toLocaleTimeString());
    if (name === null) return; // cancelled
    try {
        var d = await requestJson('/api/logs/sessions/save?name=' + encodeURIComponent(name), { method: 'POST' });
        if (d.success) {
            await loadSavedSessions();
            openTab(d.id);
        } else {
            alert(d.message || 'Failed to save');
        }
    } catch (error) {
        reportActionError(error);
    }
}

async function loadSavedSessions() {
    try {
        var d = await requestJson('/api/logs/sessions');
        savedSessionsList = d.sessions || [];
        renderTabs();
    } catch (e) { console.error('Failed to load saved log sessions:', e); }
}

async function openTab(sessionId) {
    // Initialize filter state for this tab if not exists
    if (!tabFilters[sessionId]) {
        tabFilters[sessionId] = { level: 'all', tag: '', search: '' };
    }
    // Load session data if not cached
    if (!sessionCache[sessionId]) {
        try {
            var d = await requestJson('/api/logs/sessions/' + encodeURIComponent(sessionId));
            sessionCache[sessionId] = d;
        } catch (e) { console.error('Failed to open log session:', e); return; }
    }
    switchTab(sessionId);
}

function switchTab(tabId) {
    // Save current tab's filter state
    tabFilters[activeTab] = { level: activeLevel, tag: activeTag, search: searchQuery };

    // Switch tab
    activeTab = tabId;

    // Restore new tab's filter state (or defaults)
    var f = tabFilters[tabId] || { level: 'all', tag: '', search: '' };
    activeLevel = f.level;
    activeTag = f.tag;
    searchQuery = f.search;

    // Update UI inputs to match restored state
    document.getElementById('searchInput').value = searchQuery;
    document.getElementById('tagInput').value = activeTag;
    // Update level pill active state
    document.querySelectorAll('.lv-filter-pills .lv-pill').forEach(function (pill) { pill.classList.remove('active'); });
    var pills = document.querySelectorAll('.lv-filter-pills .lv-pill');
    pills.forEach(function (pill) {
        var pillLevel = pill.textContent.trim();
        if ((activeLevel === 'all' && pillLevel === 'All') || pillLevel === activeLevel) {
            pill.classList.add('active');
        }
    });

    renderTabs();
    renderLogs();
}

async function deleteSession(sessionId, evt) {
    if (!confirm('Delete this saved session?')) return;
    try {
        await requestOk('/api/logs/sessions/' + encodeURIComponent(sessionId) + '/delete', { method: 'POST' });
    } catch (error) {
        reportActionError(error);
        return;
    }
    delete sessionCache[sessionId];
    delete tabFilters[sessionId];
    if (activeTab === sessionId) {
        activeTab = 'live';
        var f = tabFilters['live'] || { level: 'all', tag: '', search: '' };
        activeLevel = f.level; activeTag = f.tag; searchQuery = f.search;
        document.getElementById('searchInput').value = searchQuery;
        document.getElementById('tagInput').value = activeTag;
    }
    await loadSavedSessions();
    renderLogs();
}

// ─── Tab Rendering ───────────────────────────────────────────────────────

function renderTabs() {
    var tabBar = document.getElementById('tabBar');
    if (!tabBar) return;

    var html = '';

    // Live tab (always first)
    var liveActive = activeTab === 'live' ? ' lv-tab-active' : '';
    var liveIndicator = currentState === 'CAPTURING' ? '<span class="lv-tab-dot live"></span>' : '';
    html += '<div class="lv-tab' + liveActive + '" data-tab-action="switch" data-tab-id="live">'
        + liveIndicator + '● Live'
        + '</div>';

    // All saved sessions as tabs
    savedSessionsList.forEach(function (s) {
        var isActive = activeTab === s.id ? ' lv-tab-active' : '';
        html += '<div class="lv-tab lv-tab-saved' + isActive + '" data-tab-action="open" data-tab-id="' + escAttr(s.id) + '">'
            + '<span class="lv-tab-name">' + esc(s.name) + '</span>'
            + '<span class="lv-tab-count">' + s.entryCount + '</span>'
            + '<span class="lv-tab-close" data-tab-action="delete" data-tab-id="' + escAttr(s.id) + '">×</span>'
            + '</div>';
    });

    tabBar.innerHTML = html;
}

function handleTabClick(event) {
    const action = event.target.closest('[data-tab-action]');
    if (!action) return;
    const { tabAction, tabId } = action.dataset;
    if (tabAction === 'delete') {
        event.stopPropagation();
        deleteSession(tabId);
    } else if (tabAction === 'open') {
        openTab(tabId);
    } else if (tabAction === 'switch') {
        switchTab(tabId);
    }
}


// ─── Status ──────────────────────────────────────────────────────────────

async function checkStatus() {
    try {
        var d = await requestJson('/api/logs/status');
        currentState = d.state || 'IDLE';
        updateControls(d);
    } catch (e) {
        console.error('Failed to load log status:', e);
        currentState = 'ERROR';
        var badge = document.getElementById('statusBadge');
        badge.className = 'lv-status-badge error';
        document.getElementById('statusText').textContent = 'Status unavailable';
    }
}

function updateControls(data) {
    var badge = document.getElementById('statusBadge');
    var text = document.getElementById('statusText');
    var startBtn = document.getElementById('startBtn');
    var pauseBtn = document.getElementById('pauseBtn');
    var stopBtn = document.getElementById('stopBtn');

    badge.className = 'lv-status-badge';

    if (currentState === 'CAPTURING') {
        badge.classList.add('running');
        text.textContent = '● Capturing (' + (data.totalCaptured || 0) + ')';
        startBtn.disabled = true;
        pauseBtn.disabled = false; pauseBtn.textContent = '⏸ Pause'; pauseBtn.className = 'lv-btn stop';
        stopBtn.disabled = false; stopBtn.className = 'lv-btn danger';
    } else if (currentState === 'PAUSED') {
        badge.classList.add('paused');
        text.textContent = '⏸ Paused';
        startBtn.disabled = true;
        pauseBtn.disabled = false; pauseBtn.textContent = '▶ Resume'; pauseBtn.className = 'lv-btn primary';
        stopBtn.disabled = false; stopBtn.className = 'lv-btn danger';
    } else {
        badge.classList.add('idle');
        text.textContent = 'Stopped';
        startBtn.disabled = false;
        pauseBtn.disabled = true; pauseBtn.textContent = '⏸ Pause'; pauseBtn.className = 'lv-btn';
        stopBtn.disabled = true; stopBtn.className = 'lv-btn';
    }

    document.getElementById('statCaptured').textContent = (data.totalCaptured || 0) + ' captured';
    var dropped = data.totalDropped || 0;
    var droppedEl = document.getElementById('statDropped');
    droppedEl.textContent = dropped > 0 ? dropped + ' dropped' : '';
    droppedEl.style.color = dropped > 0 ? '#FF9800' : '';
    document.getElementById('statBuffer').textContent = (data.bufferSize || 0) + '/' + (data.maxBuffer || 3000) + ' in buffer';
}

// ─── Polling ─────────────────────────────────────────────────────────────

function startPolling() {
    if (refreshTimer) clearInterval(refreshTimer);
    refreshTimer = setInterval(async function () {
        await checkStatus();
        if (activeTab === 'live') {
            await loadNewEntries();
        }
    }, 1500);
}

async function loadNewEntries() {
    try {
        var url = '/api/logs/entries?limit=300&afterId=' + lastSeenId;
        var d = await requestJson(url);
        var newEntries = d.entries || [];

        if (newEntries.length > 0) {
            newEntries.reverse();
            allEntries = allEntries.concat(newEntries);
            if (allEntries.length > 2000) {
                allEntries = allEntries.slice(allEntries.length - 2000);
            }
            lastSeenId = allEntries[allEntries.length - 1].id;
            if (activeTab === 'live') renderLogs();
        }
    } catch (e) { console.error('Failed to load log entries:', e); }
}

// ─── Filtering ───────────────────────────────────────────────────────────

var levelPriority = { 'V': 0, 'D': 1, 'I': 2, 'W': 3, 'E': 4, 'F': 5 };

function setLevel(level, el) {
    activeLevel = level;
    el.closest('.lv-filter-pills').querySelectorAll('.lv-pill').forEach(function (x) { x.classList.remove('active'); });
    el.classList.add('active');
    renderLogs();
}

function applyFilters() {
    searchQuery = document.getElementById('searchInput').value.toLowerCase();
    activeTag = document.getElementById('tagInput').value.toLowerCase();
    renderLogs();
}

function getFilteredEntries(entries) {
    return entries.filter(function (e) {
        if (activeLevel !== 'all' && (levelPriority[e.level] || 0) < (levelPriority[activeLevel] || 0)) return false;
        if (activeTag && e.tag.toLowerCase().indexOf(activeTag) === -1) return false;
        if (searchQuery && (e.tag + ' ' + e.message).toLowerCase().indexOf(searchQuery) === -1) return false;
        return true;
    });
}

// ─── Rendering ───────────────────────────────────────────────────────────

var emptyStateHtml = '<div class="lv-empty"><div class="lv-empty-icon">📋</div><h3>No logs yet</h3><p>Tap "Start" to begin capturing logcat output.</p></div>';

function renderLogs() {
    var container = document.getElementById('logContainer');
    if (!container) return;

    // Determine which entries to show based on active tab
    var entries;
    if (activeTab === 'live') {
        entries = allEntries;
    } else {
        var session = sessionCache[activeTab];
        entries = session ? (session.entries || []) : [];
    }

    var filtered = getFilteredEntries(entries);

    if (filtered.length === 0) {
        if (activeTab === 'live') {
            container.innerHTML = emptyStateHtml;
        } else {
            container.innerHTML = '<div class="lv-empty"><div class="lv-empty-icon">📂</div><h3>Empty session</h3></div>';
        }
        return;
    }

    var display = filtered.slice(-500);
    var html = '';
    display.forEach(function (e) {
        var levelClass = 'lv-level-' + e.level;
        html += '<div class="lv-line ' + levelClass + '">'
            + '<span class="lv-time">' + esc(e.timestamp) + '</span>'
            + '<span class="lv-lvl lv-' + e.level + '">' + e.level + '</span>'
            + '<span class="lv-tag">' + esc(e.tag) + '</span>'
            + '<span class="lv-msg">' + esc(e.message) + '</span>'
            + '</div>';
    });

    container.innerHTML = html;

    if (autoScrollEnabled && activeTab === 'live') {
        container.scrollTop = container.scrollHeight;
    }
}

// Smart auto-scroll
document.addEventListener('DOMContentLoaded', function () {
    var container = document.getElementById('logContainer');
    if (container) {
        container.addEventListener('scroll', function () {
            var atBottom = (container.scrollHeight - container.scrollTop - container.clientHeight) < 50;
            autoScrollEnabled = atBottom;
            var cb = document.getElementById('autoScroll');
            if (cb) cb.checked = atBottom;
        });
    }
});

// ─── Utilities ───────────────────────────────────────────────────────────

function esc(s) {
    if (!s) return '';
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function escAttr(s) {
    return esc(s).replace(/"/g, '&quot;').replace(/'/g, '&#39;');
}
