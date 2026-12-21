// ── API Inspector — VPN-based network monitor (no code changes needed) ──

let allEntries = [], filteredEntries = [];
let activeProto = 'all', activeStatus = 'all';
let autoRefreshEnabled = true, refreshTimer = null;
let selectedEntry = null, currentState = 'IDLE';
let appPackageName = '', appLabel = '';

window.addEventListener('DOMContentLoaded', function () {
    checkStatus(); loadEntries(); startAutoRefresh();
});

async function requestOk(url, options) {
    const response = await fetch(url, options);
    if (!response.ok) throw new Error('HTTP ' + response.status);
    return response;
}

async function fetchJson(url, options) {
    const response = await requestOk(url, options);
    try {
        return await response.json();
    } catch (_) {
        throw new Error('Invalid JSON response (HTTP ' + response.status + ')');
    }
}

// ─── Capture Controls ────────────────────────────────────────────────────

function mainBtnClick() {
    if (currentState === 'ACTIVE_RECORDING' || currentState === 'ACTIVE_PAUSED') { toggleCapture(); }
    else { enableCapture(); }
}

async function enableCapture() {
    var btn = document.getElementById('mainBtn');
    btn.textContent = 'Starting...'; btn.disabled = true;
    showBanner('warn', '📱 Check your phone — a VPN permission dialog will appear. Tap ', 'OK', ' to allow.');
    try { await requestOk('/api/vpntraffic/vpn/start', { method: 'POST' }); }
    catch (e) { showBanner('error', 'Could not start capture: ' + e.message); btn.disabled = false; btn.textContent = 'Start Capture'; return; }
    var attempts = 0;
    var poll = setInterval(async function () {
        attempts++; await checkStatus();
        if (currentState === 'ACTIVE_RECORDING' || currentState === 'PERMISSION_DENIED' || currentState === 'ERROR' || attempts > 30) {
            clearInterval(poll);
        }
    }, 1000);
}

async function toggleCapture() {
    try {
        await requestOk('/api/vpntraffic/toggle', { method: 'POST' });
        await checkStatus();
    } catch (e) {
        showBanner('error', 'Could not update capture: ' + e.message);
    }
}

async function checkStatus() {
    try {
        var d = await fetchJson('/api/vpntraffic/status');
        currentState = d.captureState || 'IDLE';
        if (d.appPackage) {
            appPackageName = d.appPackage;
            appLabel = d.appName || d.appPackage;
            var sub = document.getElementById('pageSubtitle');
            if (sub) sub.textContent = 'Monitoring network traffic from ' + appLabel + ' — no code changes needed';
        }
        updateUI(d);
    } catch (e) {
        console.error('Failed to load VPN traffic status:', e);
        currentState = 'ERROR';
        updateUI({ captureState: 'ERROR', capturedEntries: 0, error: 'Status unavailable: ' + e.message });
    }
}

function updateUI(data) {
    var badge = document.getElementById('statusBadge');
    var text = document.getElementById('statusText');
    var btn = document.getElementById('mainBtn');
    badge.className = 'vt-status-badge';
    btn.disabled = false;

    if (currentState === 'ACTIVE_RECORDING') {
        badge.classList.add('running');
        text.textContent = '● Recording (' + (data.capturedEntries || 0) + ')';
        btn.textContent = 'Pause'; btn.className = 'vt-btn stop';
        hideBanner();
    } else if (currentState === 'ACTIVE_PAUSED') {
        badge.classList.add('paused');
        text.textContent = '⏸ Paused';
        btn.textContent = 'Resume'; btn.className = 'vt-btn primary';
        hideBanner();
    } else if (currentState === 'PERMISSION_NEEDED') {
        badge.classList.add('paused');
        text.textContent = 'Waiting...';
        btn.textContent = 'Waiting...'; btn.className = 'vt-btn'; btn.disabled = true;
        showBanner('warn', '📱 Check your device — tap ', 'OK', ' on the VPN permission dialog.');
    } else if (currentState === 'PERMISSION_DENIED') {
        badge.classList.add('error');
        text.textContent = 'Denied';
        btn.textContent = 'Try Again'; btn.className = 'vt-btn primary';
        showBanner('error', 'Permission denied. Tap ', 'Try Again', '.');
    } else if (currentState === 'ERROR') {
        badge.classList.add('error');
        text.textContent = 'Error';
        btn.textContent = 'Retry'; btn.className = 'vt-btn primary';
        var msg = data.error ? data.error : 'Something went wrong.';
        showBanner('error', msg + ' Tap ', 'Retry', '.');
    } else {
        badge.classList.add('idle');
        text.textContent = 'Not recording';
        btn.textContent = 'Start Capture'; btn.className = 'vt-btn primary';
        showBanner('info', 'Tap ', 'Start Capture', ' to begin monitoring network traffic. No code changes needed.');
    }
}

function showBanner(type, message, emphasis, suffix) {
    var b = document.getElementById('actionBanner'); if (!b) return;
    var colors = {
        info: 'border:#2196F3;color:#90CAF9;background:rgba(33,150,243,0.08)',
        warn: 'border:#FF9800;color:#FFCC80;background:rgba(255,152,0,0.08)',
        error: 'border:#f44336;color:#EF9A9A;background:rgba(244,67,54,0.08)'
    };
    var s = colors[type] || colors.info;
    b.style.cssText = 'display:block;' + s + ';border-width:1px;border-style:solid;border-radius:10px;padding:14px 18px;margin-bottom:16px;font-size:14px;line-height:1.6';
    const parts = [document.createTextNode(message)];
    if (emphasis) {
        const strong = document.createElement('strong');
        strong.textContent = emphasis;
        parts.push(strong, document.createTextNode(suffix || ''));
    }
    b.replaceChildren(...parts);
}
function hideBanner() { var b = document.getElementById('actionBanner'); if (b) b.style.display = 'none'; }

// ─── Data Loading ────────────────────────────────────────────────────────

async function loadEntries() {
    try {
        var d = await fetchJson('/api/vpntraffic/entries?limit=500');
        allEntries = d.entries || [];
        applyFilters(); updateStats();
        document.getElementById('lastUpdated').textContent = 'Updated ' + new Date().toLocaleTimeString();
    } catch (e) { console.error('Failed to load VPN traffic entries:', e); }
}

// ─── Stats ───────────────────────────────────────────────────────────────

function updateStats() {
    document.getElementById('statTotal').textContent = allEntries.length;
    document.getElementById('statHttps').textContent = allEntries.filter(function (e) { return e.protocol === 'HTTPS'; }).length;
    document.getElementById('statHttp').textContent = allEntries.filter(function (e) { return e.protocol === 'HTTP'; }).length;
    document.getElementById('statDns').textContent = allEntries.filter(function (e) { return e.protocol === 'DNS'; }).length;

    var totalBytes = 0;
    allEntries.forEach(function (e) { totalBytes += (e.totalBytes || 0); });
    document.getElementById('statTotalBytes').textContent = fmtBytes(totalBytes);
}

// ─── Filtering ───────────────────────────────────────────────────────────

function applyFilters() {
    var q = document.getElementById('searchInput').value.toLowerCase();
    filteredEntries = allEntries.filter(function (e) {
        if (activeProto !== 'all' && e.protocol !== activeProto) return false;
        if (activeStatus === 'active' && e.isComplete) return false;
        if (activeStatus === 'complete' && !e.isComplete) return false;
        if (q) {
            var searchable = [e.host, e.path, e.method, e.protocol, String(e.responseCode), e.fullUrl].join(' ').toLowerCase();
            if (searchable.indexOf(q) === -1) return false;
        }
        return true;
    });
    renderTable();
}

function setProto(p, el) {
    activeProto = p;
    el.closest('.vt-filter-pills').querySelectorAll('.vt-pill').forEach(function (x) { x.classList.remove('active'); });
    el.classList.add('active');
    applyFilters();
}

function setStatus(s, el) {
    activeStatus = s;
    el.closest('.vt-filter-pills').querySelectorAll('.vt-pill').forEach(function (x) { x.classList.remove('active'); });
    el.classList.add('active');
    applyFilters();
}

// ─── Table Rendering ─────────────────────────────────────────────────────

function renderTable() {
    var tbody = document.getElementById('trafficBody');
    var empty = document.getElementById('emptyState');
    if (!filteredEntries.length) { tbody.innerHTML = ''; empty.classList.add('visible'); return; }
    empty.classList.remove('visible');

    var html = '';
    var display = filteredEntries.slice().reverse(); // Newest first
    display.forEach(function (e) {
        // Protocol badge
        var proto = '<span class="vt-proto ' + e.protocol + '">' + e.protocol + '</span>';
        if (e.method) proto += ' <span class="vt-method ' + e.method + '">' + e.method + '</span>';

        // Host + path
        var url = '<div class="vt-url-cell"><div class="vt-host">' + esc(e.host) + '</div>';
        if (e.path && e.path !== '/') url += '<div class="vt-path">' + esc(e.path) + '</div>';
        url += '</div>';

        // Status: show response code if available, or connection state
        var status;
        if (e.responseCode && e.responseCode > 0) {
            var cls = e.responseCode >= 500 ? 's5xx' : e.responseCode >= 400 ? 's4xx' : e.responseCode >= 300 ? 's3xx' : 's2xx';
            status = '<span class="vt-status ' + cls + '">' + e.responseCode + '</span>';
        } else if (e.isComplete) {
            status = '<span class="vt-conn-done">✓ Done</span>';
        } else if (e.responseSizeBytes > 0) {
            status = '<span class="vt-conn-active">● Active</span>';
        } else {
            status = '<span class="vt-conn-pending">● Connecting</span>';
        }

        // Sent / Received
        var sent = e.requestSizeBytes > 0 ? fmtBytes(e.requestSizeBytes) : '--';
        var recv = e.responseSizeBytes > 0 ? fmtBytes(e.responseSizeBytes) : '--';

        // Latency
        var latency = '--';
        var latClass = '';
        if (e.durationMs > 0) {
            latency = e.durationMs + 'ms';
            if (e.durationMs > 3000) latClass = ' class="vt-slow-bad"';
            else if (e.durationMs > 1000) latClass = ' class="vt-slow-warn"';
        }

        var time = new Date(e.startTimeMs).toLocaleTimeString();

        html += '<tr onclick="openDetail(' + e.id + ')">'
            + '<td>' + proto + '</td>'
            + '<td>' + url + '</td>'
            + '<td>' + status + '</td>'
            + '<td style="font-family:monospace;font-size:12px;color:#888">' + sent + '</td>'
            + '<td style="font-family:monospace;font-size:12px;color:#4FC3F7">' + recv + '</td>'
            + '<td' + latClass + '>' + latency + '</td>'
            + '<td style="font-size:11px;color:#666">' + time + '</td>'
            + '</tr>';
    });
    tbody.innerHTML = html;
}

// ─── Detail Panel ────────────────────────────────────────────────────────

async function openDetail(id) {
    try {
    selectedEntry = await fetchJson('/api/vpntraffic/entry/' + encodeURIComponent(id));
    var e = selectedEntry;

    document.getElementById('detailMethod').textContent = e.method || e.protocol;
    document.getElementById('detailMethod').className = 'vt-detail-method ' + (e.method || e.protocol);
    document.getElementById('detailUrl').textContent = e.fullUrl || e.host;

    var metaHtml = '<span>Protocol: <strong>' + e.protocol + '</strong></span>'
        + '<span>Status: <strong>' + (e.responseCode || (e.isComplete ? 'Done' : 'Active')) + '</strong></span>'
        + '<span>Latency: <strong>' + (e.durationMs > 0 ? e.durationMs + 'ms' : '--') + '</strong></span>'
        + '<span>Sent: <strong>' + fmtBytes(e.requestSizeBytes) + '</strong></span>'
        + '<span>Received: <strong>' + fmtBytes(e.responseSizeBytes) + '</strong></span>';
    document.getElementById('detailMeta').innerHTML = metaHtml;

    showDetailTab('request', document.querySelector('.vt-dtab'));
    document.getElementById('detailOverlay').classList.add('visible');
    document.getElementById('detailPanel').classList.add('open');
    } catch (error) {
        console.error('Failed to load traffic detail:', error);
        showBanner('error', 'Could not load request details: ' + error.message);
    }
}

function showDetailTab(tab, el) {
    document.querySelectorAll('.vt-dtab').forEach(function (t) { t.classList.remove('active'); });
    if (el) el.classList.add('active');
    ['request', 'response', 'curl'].forEach(function (t) {
        var d = document.getElementById('detail' + t.charAt(0).toUpperCase() + t.slice(1));
        if (d) d.style.display = t === tab ? 'block' : 'none';
    });
    if (!selectedEntry) return;
    var e = selectedEntry;

    if (tab === 'request') {
        var html = '<h4>Request Headers</h4>' + headerTable(e.requestHeaders);
        if (e.requestBody) {
            html += '<h4>Request Body</h4><pre class="vt-body-pre">' + esc(tryPrettyJson(e.requestBody)) + '</pre>';
        }
        if (!Object.keys(e.requestHeaders || {}).length && !e.requestBody) {
            html += '<p style="color:#555">Request details not available for HTTPS (encrypted at packet level).</p>';
        }
        document.getElementById('detailRequest').innerHTML = html;
    } else if (tab === 'response') {
        var html = '<h4>Response Headers</h4>' + headerTable(e.responseHeaders);
        if (e.responseBody) {
            html += '<h4>Response Body</h4><pre class="vt-body-pre">' + esc(tryPrettyJson(e.responseBody)) + '</pre>';
        } else {
            html += '<p style="color:#555">Response body not available for HTTPS (encrypted at packet level).</p>';
        }
        document.getElementById('detailResponse').innerHTML = html;
    } else {
        var info = e.method
            ? "curl -X " + e.method + " '" + (e.fullUrl || e.host) + "'"
            : "# HTTPS — method/path not visible at packet level\n# Host: " + e.host + "\n# Bytes sent: " + fmtBytes(e.requestSizeBytes) + "\n# Bytes received: " + fmtBytes(e.responseSizeBytes);
        document.getElementById('detailCurl').innerHTML =
            '<div style="position:relative">'
            + '<button class="vt-copy-btn" onclick="copyCurl()">📋 Copy</button>'
            + '<pre class="vt-curl-pre" id="curlText">' + esc(info) + '</pre>'
            + '</div>';
    }
}

function copyCurl() {
    var text = document.getElementById('curlText');
    if (!text) return;
    navigator.clipboard.writeText(text.textContent).then(function () {
        var btn = document.querySelector('.vt-copy-btn');
        if (btn) { btn.textContent = '✅ Copied!'; setTimeout(function () { btn.textContent = '📋 Copy'; }, 2000); }
    });
}

function headerTable(h) {
    if (!h || !Object.keys(h).length) return '<p style="color:#555">Not available (encrypted)</p>';
    var rows = '';
    Object.keys(h).forEach(function (k) {
        rows += '<tr><td>' + esc(k) + '</td><td>' + esc(h[k]) + '</td></tr>';
    });
    return '<table class="vt-headers-table">' + rows + '</table>';
}

function closeDetail() {
    document.getElementById('detailOverlay').classList.remove('visible');
    document.getElementById('detailPanel').classList.remove('open');
    selectedEntry = null;
}

// ─── Actions ─────────────────────────────────────────────────────────────

async function clearTraffic() {
    if (!confirm('Clear all captured traffic?')) return;
    try {
        await requestOk('/api/vpntraffic/clear', { method: 'POST' });
        allEntries = []; filteredEntries = [];
        renderTable(); updateStats();
    } catch (error) {
        showBanner('error', 'Could not clear traffic: ' + error.message);
    }
}

// ─── Auto-refresh ────────────────────────────────────────────────────────

function toggleAutoRefresh(en) {
    autoRefreshEnabled = en;
    if (en) startAutoRefresh(); else stopAutoRefresh();
}
function startAutoRefresh() {
    stopAutoRefresh();
    refreshTimer = setInterval(async function () {
        if (autoRefreshEnabled) { await checkStatus(); await loadEntries(); }
    }, 2000);
}
function stopAutoRefresh() {
    if (refreshTimer) { clearInterval(refreshTimer); refreshTimer = null; }
}

// ─── Utilities ───────────────────────────────────────────────────────────

function esc(s) { if (!s) return ''; return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;'); }
function fmtBytes(b) { if (!b) return '0 B'; if (b < 1024) return b + ' B'; if (b < 1048576) return (b / 1024).toFixed(1) + ' KB'; return (b / 1048576).toFixed(2) + ' MB'; }
function tryPrettyJson(s) { try { return JSON.stringify(JSON.parse(s), null, 2); } catch (e) { return s; } }
