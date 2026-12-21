let currentPath = '';
let cacheRoot = '';
let isSearchMode = false;
let searchTimeout = null;

// Event Listeners
document.getElementById('btnGoBack').addEventListener('click', goBack);
document.getElementById('btnRefresh').addEventListener('click', refresh);
document.getElementById('btnGoRoot').addEventListener('click', goRoot);
document.getElementById('btnClearAll').addEventListener('click', clearAllCache);
document.getElementById('copyPathBtn').addEventListener('click', copyPath);
document.getElementById('clearSearchBtn').addEventListener('click', clearSearch);
document.getElementById('fileList').addEventListener('click', handleFileListClick);

document.getElementById('searchInput').addEventListener('input', (e) => {
    const query = e.target.value.trim();
    if (searchTimeout) clearTimeout(searchTimeout);
    searchTimeout = setTimeout(() => {
        if (query) {
            performSearch(query);
        } else {
            clearSearch();
        }
    }, 300);
});

function goBack() {
    if (isSearchMode) {
        clearSearch();
    } else {
        if (currentPath && currentPath !== cacheRoot) {
            const parent = currentPath.slice(0, currentPath.lastIndexOf('/'));
            loadCacheFiles(parent === cacheRoot ? '' : parent);
        }
    }
}

function refresh() {
    if (isSearchMode) {
        const query = document.getElementById('searchInput').value.trim();
        if (query) performSearch(query);
    } else {
        loadCacheFiles(currentPath);
    }
}

function goRoot() {
    clearSearch();
    loadCacheFiles('');
}

function clearSearch() {
    document.getElementById('searchInput').value = '';
    document.getElementById('searchInfo').style.display = 'none';
    isSearchMode = false;
    loadCacheFiles(currentPath);
}

function copyPath() {
    const path = document.getElementById('currentPath').textContent;
    navigator.clipboard.writeText(path)
        .then(() => showToast('Path copied!'))
        .catch(() => showToast('Failed to copy', 'error'));
}

async function loadCacheStats() {
    try {
        const data = await fetchJson('/api/cache/stats');
        if (data) {
            document.getElementById('statFiles').textContent = data.totalFiles || 0;
            document.getElementById('statDirs').textContent = data.totalDirectories || 0;
            document.getElementById('statSize').textContent = data.readableTotalSize || '0 B';
        }
    } catch (error) {
        console.error('Error loading stats:', error);
        showToast(error.message, 'error');
    }
}

async function loadCacheFiles(path) {
    try {
        showLoading();

        const data = await fetchJson('/api/cache/list?path=' + encodeURIComponent(path));

        if (data.error) {
            showToast(data.error, 'error');
            showEmpty('⚠️', 'Error', data.error);
            return;
        }

        currentPath = path;
        cacheRoot = data.cacheDirectory;

        // Update path display
        let displayPath = '/cache';
        if (data.files && data.files.length > 0) {
            const firstFilePath = data.files[0].path;
            const fileName = data.files[0].name;
            displayPath = firstFilePath.substring(0, firstFilePath.lastIndexOf(fileName));
            if (displayPath.endsWith('/')) displayPath = displayPath.slice(0, -1);
        } else if (data.cacheDirectory) {
            displayPath = data.cacheDirectory;
        }

        document.getElementById('currentPath').textContent = displayPath;
        document.getElementById('fileCount').textContent = (data.files || []).length;

        displayFiles(data.files || [], false);
    } catch (error) {
        console.error('Error:', error);
        showToast('Failed to load files', 'error');
        showEmpty('⚠️', 'Error', 'Failed to load cache files');
    }
}

async function performSearch(query) {
    try {
        isSearchMode = true;
        document.getElementById('currentPath').textContent = '🔍 Search: "' + query + '"';
        showLoading();

        const data = await fetchJson('/api/cache/search?query=' + encodeURIComponent(query));

        if (data.error) {
            showToast(data.error, 'error');
            return;
        }

        const files = data.files || [];
        document.getElementById('fileCount').textContent = files.length;

        if (!files.length) {
            document.getElementById('searchInfo').style.display = 'none';
            showEmpty('🔍', 'No Results', 'No files found matching "' + query + '"');
            return;
        }

        const searchInfo = document.getElementById('searchInfo');
        const summary = document.createElement('strong');
        summary.textContent = 'Found ' + files.length + ' result' + (files.length !== 1 ? 's' : '');
        searchInfo.replaceChildren(summary, document.createTextNode(' for "' + query + '"'));
        document.getElementById('searchInfo').style.display = 'block';

        displayFiles(files, true, query);
    } catch (error) {
        console.error('Search error:', error);
        showToast('Search failed', 'error');
    }
}

function displayFiles(files, isSearch, query = '') {
    const container = document.getElementById('fileList');

    if (!files.length) {
        showEmpty('📭', 'Empty', 'This cache directory is empty');
        return;
    }

    // Sort: folders first
    files.sort((a, b) => {
        if (a.isDirectory && !b.isDirectory) return -1;
        if (!a.isDirectory && b.isDirectory) return 1;
        return a.name.localeCompare(b.name);
    });

    const fragment = document.createDocumentFragment();
    files.forEach(file => {
        const icon = getFileIcon(file);
        const size = file.isDirectory ? '--' : file.readableSize;
        const date = file.lastModifiedFormatted || formatDate(file.lastModified);
        const itemClass = file.isDirectory ? 'cb-file-item folder' : 'cb-file-item';
        const row = element('div', itemClass);
        row.dataset.path = file.path || '';
        row.dataset.directory = String(!!file.isDirectory);
        row.append(element('div', 'cb-file-icon', icon));
        const info = element('div', 'cb-file-info');
        const name = element('div', 'cb-file-name');
        if (isSearch && query) highlightMatch(name, file.name, query);
        else name.textContent = file.name || '';
        info.append(name);
        if (isSearch) info.append(element('div', 'cb-file-path', file.path || ''));
        const meta = element('div', 'cb-file-meta');
        meta.append(
            element('span', '', '📏 ' + (size || '')),
            element('span', '', '📅 ' + (date || '')),
            element('span', '', '📄 ' + (file.mimeType || 'unknown'))
        );
        info.append(meta);
        row.append(info);
        const actions = element('div', 'cb-file-actions');
        if (!file.isDirectory) {
            actions.append(actionButton('view', file, '👁️', 'View'), actionButton('download', file, '⬇️', 'Download'));
        }
        actions.append(actionButton('delete', file, '🗑️', 'Delete', true));
        row.append(actions);
        fragment.append(row);
    });
    container.replaceChildren(fragment);
}

function actionButton(action, file, text, title, danger = false) {
    const button = element('button', 'cb-action-btn' + (danger ? ' danger' : ''), text);
    button.type = 'button';
    button.title = title;
    button.dataset.action = action;
    button.dataset.path = file.path || '';
    button.dataset.name = file.name || '';
    button.dataset.directory = String(!!file.isDirectory);
    return button;
}

function handleFileListClick(event) {
    const button = event.target.closest('button[data-action]');
    if (button) {
        event.stopPropagation();
        const { action, path, name, directory } = button.dataset;
        if (action === 'view') viewFile(path, name);
        else if (action === 'download') downloadFile(path, name);
        else if (action === 'delete') deleteFile(path, name, directory === 'true');
        return;
    }
    const row = event.target.closest('.cb-file-item.folder');
    if (row) loadCacheFiles(row.dataset.path);
}

function getFileIcon(file) {
    if (file.isDirectory) return '📁';
    const ext = (file.extension || file.name.split('.').pop() || '').toLowerCase();
    const icons = {
        'jpg': '🖼️', 'jpeg': '🖼️', 'png': '🖼️', 'gif': '🖼️', 'webp': '🖼️', 'svg': '🖼️',
        'mp4': '🎬', 'avi': '🎬', 'mkv': '🎬', 'mov': '🎬', 'webm': '🎬',
        'mp3': '🎵', 'wav': '🎵', 'flac': '🎵', 'aac': '🎵', 'ogg': '🎵',
        'pdf': '📕', 'doc': '📘', 'docx': '📘', 'xls': '📗', 'xlsx': '📗',
        'txt': '📄', 'md': '📄', 'json': '📋', 'xml': '📋', 'csv': '📊',
        'zip': '📦', 'rar': '📦', '7z': '📦', 'tar': '📦', 'gz': '📦',
        'log': '📝', 'sql': '🗄️', 'db': '🗄️', 'sqlite': '🗄️',
        'html': '🌐', 'css': '🎨', 'js': '💛'
    };
    return icons[ext] || '📄';
}

function formatDate(timestamp) {
    if (!timestamp) return 'Unknown';
    return new Date(timestamp).toLocaleDateString('en-GB', {
        day: '2-digit', month: 'short', year: 'numeric'
    });
}

function highlightMatch(container, text, query) {
    text = String(text || '');
    query = String(query || '');
    if (!query) {
        container.textContent = text;
        return;
    }
    const lowerText = text.toLowerCase();
    const lowerQuery = query.toLowerCase();
    let start = 0;
    let index;
    while ((index = lowerText.indexOf(lowerQuery, start)) !== -1) {
        container.append(document.createTextNode(text.slice(start, index)));
        container.append(element('span', 'cb-highlight', text.slice(index, index + query.length)));
        start = index + query.length;
    }
    container.append(document.createTextNode(text.slice(start)));
}

async function viewFile(filePath, fileName) {
    try {
        showToast('Loading file...', 'info');
        const data = await fetchJson('/api/cache/view?path=' + encodeURIComponent(filePath));

        const content = String(data.content || '');
        const maxLength = 10000;
        const displayContent = content.length > maxLength ? content.substring(0, maxLength) + '\n\n... (truncated)' : content;

        const modal = document.createElement('div');
        modal.className = 'cb-modal';
        const modalContent = element('div', 'cb-modal-content');
        const header = element('div', 'cb-modal-header');
        const title = element('h3', '', fileName);
        const close = element('button', 'cb-modal-close', '×');
        close.type = 'button';
        close.addEventListener('click', () => modal.remove());
        header.append(title, close);
        const body = element('div', 'cb-modal-body');
        body.append(element('pre', '', displayContent));
        modalContent.append(header, body);
        modal.append(modalContent);
        document.body.appendChild(modal);
        modal.addEventListener('click', (e) => { if (e.target === modal) modal.remove(); });
    } catch (error) {
        showToast(error.message || 'Failed to load file', 'error');
    }
}

function downloadFile(filePath, fileName) {
    window.location.href = '/api/cache/download?path=' + encodeURIComponent(filePath);
    showToast('Downloading ' + fileName + '...', 'info');
}

async function deleteFile(filePath, fileName, isDirectory) {
    if (!confirm('Delete ' + (isDirectory ? 'folder' : 'file') + ': ' + fileName + '?')) return;

    try {
        showToast('Deleting...', 'info');
        const data = await fetchJson('/api/cache/delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ path: filePath })
        });

        if (data.success) {
            showToast('Deleted successfully!');
            if (isSearchMode) {
                const query = document.getElementById('searchInput').value.trim();
                if (query) performSearch(query);
            } else {
                loadCacheFiles(currentPath);
            }
            loadCacheStats();
        } else {
            showToast(data.error || 'Failed to delete', 'error');
        }
    } catch (error) {
        showToast(error.message || 'Failed to delete', 'error');
    }
}

async function clearAllCache() {
    if (!confirm('Clear ALL cache files? This cannot be undone!')) return;

    try {
        showToast('Clearing cache...', 'info');
        const data = await fetchJson('/api/cache/clear-all', { method: 'POST' });

        if (data.success) {
            showToast('Cache cleared successfully!');
            loadCacheFiles('');
            loadCacheStats();
        } else {
            showToast(data.error || 'Failed to clear cache', 'error');
        }
    } catch (error) {
        showToast(error.message || 'Failed to clear cache', 'error');
    }
}

function showLoading() {
    document.getElementById('fileList').innerHTML = `
        <div class="cb-empty">
            <div class="icon">⏳</div>
            <h3>Loading...</h3>
        </div>
    `;
}

function showEmpty(icon, title, message) {
    document.getElementById('fileList').innerHTML = `
        <div class="cb-empty">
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

function element(tag, className, text) {
    const node = document.createElement(tag);
    if (className) node.className = className;
    if (text !== undefined) node.textContent = String(text == null ? '' : text);
    return node;
}

async function fetchJson(url, options) {
    const response = await fetch(url, options);
    let data;
    try {
        data = await response.json();
    } catch (_) {
        throw new Error('Invalid JSON response (HTTP ' + response.status + ')');
    }
    if (!response.ok) throw new Error(data && (data.error || data.message) || 'HTTP ' + response.status);
    return data;
}

function showToast(message, type = 'success') {
    const existing = document.querySelector('.cb-toast');
    if (existing) existing.remove();

    const toast = document.createElement('div');
    toast.className = 'cb-toast' + (type !== 'success' ? ' ' + type : '');
    toast.textContent = message;
    document.body.appendChild(toast);

    setTimeout(() => {
        toast.style.opacity = '0';
        toast.style.transform = 'translateY(20px)';
        toast.style.transition = 'all 0.3s';
        setTimeout(() => toast.remove(), 300);
    }, 2500);
}

// Initial load
loadCacheStats();
loadCacheFiles(currentPath);
