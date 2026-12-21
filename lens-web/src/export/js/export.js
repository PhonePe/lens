let exports = [];
let isExporting = false;

async function responseJson(response) {
    let result;
    try {
        result = await response.json();
    } catch (_) {
        throw new Error('Invalid JSON response (HTTP ' + response.status + ')');
    }
    if (!response.ok) throw new Error(result && result.error || 'HTTP ' + response.status);
    return result;
}

async function loadExports() {
    try {
        showLoading();

        const response = await fetch('/api/export/list');
        const result = await responseJson(response);
        exports = result;

        document.getElementById('totalExports').textContent = exports.length;
        document.getElementById('showingCount').textContent = exports.length;

        // Calculate total size (placeholder since size not in API)
        document.getElementById('totalSize').textContent = '-';

        displayExports();
    } catch (error) {
        console.error('Error loading exports:', error);
        showEmpty('⚠️', 'Error loading exports', error.message);
    }
}

function displayExports() {
    const container = document.getElementById('exportContainer');

    if (exports.length === 0) {
        showEmpty('📭', 'No exports yet', 'Click "Export Now" to create your first debug export');
        return;
    }

    const html = exports.map((exp, index) => {
        const formattedTime = formatTimestamp(exp.timestamp);

        return `
            <div class="ex-item" data-filename="${escapeHtml(exp.fileName)}">
                <div class="ex-item-header">
                    <div class="ex-item-info">
                        <div class="ex-item-name">
                            <span class="icon">📦</span>
                            ${escapeHtml(exp.fileName)}
                        </div>
                        <div class="ex-item-meta">
                            <span class="ex-item-time">🕒 ${formattedTime}</span>
                        </div>
                    </div>
                    <div class="ex-item-actions">
                        <button class="ex-action-btn download" data-action="download" title="Download">
                            📥 Download
                        </button>
                        <button class="ex-action-btn danger" data-action="delete" title="Delete">
                            🗑️
                        </button>
                    </div>
                </div>
            </div>
        `;
    }).join('');

    container.innerHTML = html;

    // Add event listeners
    container.querySelectorAll('.ex-action-btn').forEach(btn => {
        btn.addEventListener('click', function(e) {
            e.stopPropagation();
            const item = this.closest('.ex-item');
            const fileName = item.dataset.filename;
            const action = this.dataset.action;

            if (action === 'download') downloadExport(fileName);
            else if (action === 'delete') deleteExport(fileName);
        });
    });
}

function formatTimestamp(timestamp) {
    // timestamp format: "yyyy-MM-dd_HH-mm-ss"
    if (!timestamp) return 'Unknown';

    try {
        // Parse: 2024-12-06_14-30-45
        const parts = timestamp.split('_');
        if (parts.length !== 2) return timestamp;

        const datePart = parts[0]; // 2024-12-06
        const timePart = parts[1]; // 14-30-45

        const dateParts = datePart.split('-');
        const timeParts = timePart.split('-');

        if (dateParts.length !== 3 || timeParts.length !== 3) return timestamp;

        const year = dateParts[0];
        const month = dateParts[1];
        const day = dateParts[2];
        const hour = timeParts[0];
        const minute = timeParts[1];
        const second = timeParts[2];

        // Format: 06 Dec 2024, 14:30:45
        const monthNames = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 
                           'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
        const monthName = monthNames[parseInt(month, 10) - 1] || month;

        return `${day} ${monthName} ${year}, ${hour}:${minute}:${second}`;
    } catch (e) {
        return timestamp;
    }
}

async function createExport() {
    if (isExporting) {
        showToast('Export already in progress...', 'warning');
        return;
    }

    isExporting = true;
    const btn = document.getElementById('exportButton');
    const progress = document.getElementById('exportProgress');

    btn.disabled = true;
    btn.textContent = '⏳ Exporting...';
    progress.classList.add('active');

    try {
        const response = await fetch('/api/export/create', {
            method: 'POST'
        });

        const result = await responseJson(response);
        if (result.success) {
            showToast('Export created successfully!');
            loadExports();
        } else {
            showToast(result.error || 'Failed to create export', 'error');
        }
    } catch (error) {
        console.error('Error creating export:', error);
        showToast(error.message || 'Error creating export', 'error');
    } finally {
        isExporting = false;
        btn.disabled = false;
        btn.textContent = '🚀 EXPORT NOW';
        progress.classList.remove('active');
    }
}

function downloadExport(fileName) {
    const url = `/api/export/download/${encodeURIComponent(fileName)}`;
    const a = document.createElement('a');
    a.href = url;
    a.download = fileName;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    showToast('Download started!');
}

async function deleteExport(fileName) {
    if (!confirm(`Delete "${fileName}"?`)) return;

    try {
        const formData = new URLSearchParams();
        formData.append('fileName', fileName);

        const response = await fetch('/api/export/delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
            body: formData
        });

        const result = await responseJson(response);
        if (result.success) {
            showToast('Export deleted!');
            loadExports();
        } else {
            showToast(result.error || 'Failed to delete export', 'error');
        }
    } catch (error) {
        console.error('Error deleting export:', error);
        showToast(error.message || 'Error deleting export', 'error');
    }
}

async function clearAllExports() {
    if (!confirm('Delete ALL exports? This cannot be undone.')) return;

    try {
        const response = await fetch('/api/export/clear', {
            method: 'POST'
        });

        const result = await responseJson(response);
        if (result.success) {
            showToast('All exports cleared!');
            loadExports();
        } else {
            showToast(result.error || 'Failed to clear exports', 'error');
        }
    } catch (error) {
        console.error('Error clearing exports:', error);
        showToast(error.message || 'Error clearing exports', 'error');
    }
}

function showLoading() {
    document.getElementById('exportContainer').innerHTML = `
        <div class="ex-empty">
            <div class="icon">⏳</div>
            <h3>Loading...</h3>
        </div>
    `;
}

function showEmpty(icon, title, message) {
    document.getElementById('exportContainer').innerHTML = `
        <div class="ex-empty">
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

function showToast(message, type = 'success') {
    const existing = document.querySelector('.ex-toast');
    if (existing) existing.remove();

    const toast = document.createElement('div');
    toast.className = 'ex-toast' + (type !== 'success' ? ' ' + type : '');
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
document.getElementById('exportButton').addEventListener('click', createExport);
document.getElementById('refreshBtn').addEventListener('click', loadExports);
document.getElementById('clearAllBtn').addEventListener('click', clearAllExports);

// Initial load
loadExports();
