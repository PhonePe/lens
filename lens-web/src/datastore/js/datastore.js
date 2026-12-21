let datastoreFiles = [];
let allData = [];
let currentFile = null;
let currentFileData = [];
let recentChanges = [];

async function datastoreResponseJson(response, { allowArray = false, requireSuccess = false } = {}) {
    let data;
    try {
        data = await response.json();
    } catch {
        data = null;
    }
    if (!response.ok) {
        throw new Error(data?.error || data?.message || `Request failed (${response.status})`);
    }
    if (!data || typeof data !== 'object' || (!allowArray && Array.isArray(data))) {
        throw new Error('Invalid DataStore API response');
    }
    if (requireSuccess && typeof data.success !== 'boolean') {
        throw new Error('Invalid DataStore operation response');
    }
    return data;
}

// Initialize
document.addEventListener('DOMContentLoaded', () => {
    loadDataStoreData();
});

async function loadDataStoreData() {
    try {
        // Load files and data
        const response = await fetch('/api/datastore/list');
        const data = await datastoreResponseJson(response);
        if (!Array.isArray(data.files) || !Array.isArray(data.allData)) {
            throw new Error('Invalid DataStore list response');
        }

        datastoreFiles = data.files || [];
        allData = data.allData || [];

        // Update stats
        document.getElementById('totalFiles').textContent = datastoreFiles.length;
        document.getElementById('totalKeys').textContent = allData.length;

        // Render file list
        renderFileList();

        // Load recent changes
        await loadRecentChanges();

        // Update file selector in modal
        updateFileSelector();

        // If we had a file selected, reload it
        if (currentFile) {
            selectFile(currentFile);
        }
    } catch (error) {
        console.error('Error loading DataStore data:', error);
        showToast('Error loading DataStore data', 'error');
    }
}

async function loadRecentChanges() {
    try {
        const response = await fetch('/api/datastore/recent-changes');
        const data = await datastoreResponseJson(response, { allowArray: true });
        recentChanges = Array.isArray(data) ? data : data.changes;
        if (!Array.isArray(recentChanges)) throw new Error('Invalid DataStore history response');
        document.getElementById('totalChanges').textContent = recentChanges.length;
        renderRecentChanges();
    } catch (error) {
        console.error('Error loading recent changes:', error);
        showToast('Error loading recent changes', 'error');
    }
}

function formatFileSize(bytes) {
    if (bytes === 0) return '0 B';
    const k = 1024;
    const sizes = ['B', 'KB', 'MB', 'GB'];
    const i = Math.floor(Math.log(bytes) / Math.log(k));
    return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
}

function renderFileList() {
    const container = document.getElementById('fileList');

    if (datastoreFiles.length === 0) {
        container.innerHTML = `
            <div class="ds-empty-state" style="padding: 20px;">
                <div class="icon">📭</div>
                <p style="color: #888;">No DataStore files found</p>
            </div>
        `;
        return;
    }

    container.innerHTML = datastoreFiles.map(file => {
        const count = allData.filter(d => d.fileName === file.name).length;
        const isActive = currentFile === file.name;
        const typeClass = (file.type || 'Preferences').toLowerCase();
        const typeLabel = file.type || 'Preferences';
        const fileSize = formatFileSize(file.size || 0);
        const hasWarning = count === 0 && file.size > 0;
        return `
            <div class="ds-file-item ${isActive ? 'active' : ''}" onclick="selectFile('${escapeHtml(file.name)}')">
                <div class="file-row">
                    <span class="icon">🗃️</span>
                    <span class="name" title="${escapeHtml(file.name)}">${escapeHtml(file.name)}</span>
                </div>
                <div class="meta-row">
                    <span class="ds-file-type-badge ${typeClass}">${typeLabel}</span>
                    <span class="meta-item">
                        <span class="meta-icon">🔑</span>
                        <span class="keys-count">${hasWarning ? '⚠️ ' : ''}${count} keys</span>
                    </span>
                    <span class="meta-item">
                        <span class="meta-icon">📦</span>
                        <span class="file-size">${fileSize}</span>
                    </span>
                </div>
            </div>
        `;
    }).join('');
}

function renderRecentChanges() {
    const container = document.getElementById('recentChanges');

    if (recentChanges.length === 0) {
        container.innerHTML = '<div class="ds-recent-empty">No recent changes</div>';
        return;
    }

    container.innerHTML = recentChanges.slice(0, 20).map(change => {
        const time = new Date(change.timestamp).toLocaleTimeString();
        return `
            <div class="ds-recent-item ${change.changeType}">
                <div class="ds-recent-item-header">
                    <span class="ds-recent-item-type ${change.changeType}">${change.changeType}</span>
                    <span class="ds-recent-item-time">${time}</span>
                </div>
                <div class="ds-recent-item-key" onclick="selectFile('${escapeHtml(change.fileName)}')">${escapeHtml(change.key)}</div>
                <div class="ds-recent-item-file">📁 ${escapeHtml(change.fileName)}</div>
            </div>
        `;
    }).join('');
}

function selectFile(fileName) {
    currentFile = fileName;
    currentFileData = allData.filter(d => d.fileName === fileName);

    // Update UI
    renderFileList();
    document.getElementById('tableTitle').innerHTML = `<span class="file-name">${escapeHtml(fileName)}</span>`;
    document.getElementById('tableIcon').textContent = '📄';
    document.getElementById('tableActions').style.display = 'flex';

    renderTable();
}

function renderTable() {
    const container = document.getElementById('tableContainer');
    const searchKey = document.getElementById('searchKey').value.toLowerCase();
    const searchValue = document.getElementById('searchValue').value.toLowerCase();

    let filtered = currentFileData;
    if (searchKey) {
        filtered = filtered.filter(d => d.key.toLowerCase().includes(searchKey));
    }
    if (searchValue) {
        filtered = filtered.filter(d => d.value.toString().toLowerCase().includes(searchValue));
    }

    if (filtered.length === 0) {
        container.innerHTML = `
            <div class="ds-empty-state">
                <div class="icon">🔍</div>
                <h3>No Entries Found</h3>
                <p>${currentFileData.length === 0 ? 'This DataStore file is empty' : 'No entries match your search'}</p>
            </div>
        `;
        return;
    }

    container.innerHTML = `
        <table class="ds-table">
            <thead>
                <tr>
                    <th>Key</th>
                    <th>Value</th>
                    <th>Type</th>
                    <th>Actions</th>
                </tr>
            </thead>
            <tbody>
                ${filtered.map((entry, index) => `
                    <tr id="row-${index}">
                        <td class="ds-key-cell">${escapeHtml(entry.key)}</td>
                        <td class="ds-value-cell">
                            <div class="ds-value-display" id="display-${index}">${escapeHtml(entry.value.toString())}</div>
                            <div class="ds-value-edit" id="edit-${index}">
                                <textarea class="ds-value-textarea" id="textarea-${index}">${escapeHtml(entry.value.toString())}</textarea>
                                <div class="ds-edit-actions" id="actions-${index}">
                                    <button class="ds-btn ds-btn-save" onclick="saveEntry(${index}, '${escapeHtml(entry.fileName)}', '${escapeHtml(entry.key)}', '${escapeHtml(entry.type)}')">💾 Save</button>
                                    <button class="ds-btn ds-btn-cancel" onclick="cancelEdit(${index})">✖️ Cancel</button>
                                </div>
                            </div>
                        </td>
                        <td><span class="ds-type-badge ds-type-${entry.type}">${entry.type}</span></td>
                        <td class="ds-actions-cell">
                            <button class="ds-btn ds-btn-edit" id="editBtn-${index}" onclick="startEdit(${index})">✏️ Edit</button>
                            <button class="ds-btn ds-btn-delete" id="deleteBtn-${index}" onclick="deleteEntry('${escapeHtml(entry.fileName)}', '${escapeHtml(entry.key)}', '${escapeHtml(entry.type)}')">🗑️</button>
                        </td>
                    </tr>
                `).join('')}
            </tbody>
        </table>
    `;
}

function filterEntries() {
    if (currentFile) {
        renderTable();
    }
}

function startEdit(index) {
    document.getElementById('display-' + index).style.display = 'none';
    document.getElementById('edit-' + index).style.display = 'block';
    document.getElementById('actions-' + index).style.display = 'flex';
    document.getElementById('editBtn-' + index).style.display = 'none';
    document.getElementById('deleteBtn-' + index).style.display = 'none';
}

function cancelEdit(index) {
    document.getElementById('display-' + index).style.display = 'block';
    document.getElementById('edit-' + index).style.display = 'none';
    document.getElementById('actions-' + index).style.display = 'none';
    document.getElementById('editBtn-' + index).style.display = 'inline-flex';
    document.getElementById('deleteBtn-' + index).style.display = 'inline-flex';
}

async function saveEntry(index, fileName, key, type) {
    const newValue = document.getElementById('textarea-' + index).value;

    try {
        const response = await fetch('/api/datastore/update', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ fileName, key, value: newValue, type })
        });

        const result = await datastoreResponseJson(response, { requireSuccess: true });

        if (result.success) {
            showToast('✓ Entry updated successfully', 'success');
            await loadDataStoreData();
            selectFile(currentFile);
        } else {
            showToast('✗ ' + (result.error || 'Failed to update'), 'error');
        }
    } catch (error) {
        console.error('Error updating entry:', error);
        showToast('✗ ' + (error.message || 'Error updating entry'), 'error');
    }
}

async function deleteEntry(fileName, key, type) {
    if (!confirm(`Delete key "${key}"?\n\nThis action cannot be undone.`)) return;

    try {
        const response = await fetch('/api/datastore/delete', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ fileName, key, type })
        });

        const result = await datastoreResponseJson(response, { requireSuccess: true });

        if (result.success) {
            showToast('✓ Entry deleted successfully', 'success');
            await loadDataStoreData();
            selectFile(currentFile);
        } else {
            showToast('✗ ' + (result.error || 'Failed to delete'), 'error');
        }
    } catch (error) {
        console.error('Error deleting entry:', error);
        showToast('✗ ' + (error.message || 'Error deleting entry'), 'error');
    }
}

async function clearCurrentFile() {
    if (!currentFile) return;

    if (!confirm(`Clear all data from "${currentFile}"?\n\nThis will delete ALL entries and cannot be undone!`)) return;

    try {
        const response = await fetch('/api/datastore/clear-all', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ fileName: currentFile })
        });

        const result = await datastoreResponseJson(response, { requireSuccess: true });

        if (result.success) {
            showToast('✓ DataStore file cleared', 'success');
            await loadDataStoreData();
            selectFile(currentFile);
        } else {
            showToast('✗ ' + (result.error || 'Failed to clear'), 'error');
        }
    } catch (error) {
        console.error('Error clearing file:', error);
        showToast('✗ ' + (error.message || 'Error clearing file'), 'error');
    }
}

async function clearRecentChanges() {
    if (!confirm('Clear all recent changes history?')) return;

    try {
        const response = await fetch('/api/datastore/clear-changes', {
            method: 'POST'
        });

        const result = await datastoreResponseJson(response, { requireSuccess: true });

        if (result.success) {
            showToast('✓ History cleared', 'success');
            await loadRecentChanges();
        } else {
            showToast('✗ ' + (result.error || 'Failed to clear history'), 'error');
        }
    } catch (error) {
        console.error('Error clearing history:', error);
        showToast('✗ ' + (error.message || 'Error clearing history'), 'error');
    }
}

function updateFileSelector() {
    const select = document.getElementById('addFileName');
    select.innerHTML = datastoreFiles.map(f => 
        `<option value="${escapeHtml(f.name)}">${escapeHtml(f.name)}</option>`
    ).join('');

    if (currentFile) {
        select.value = currentFile;
    }
}

function showAddModal() {
    if (datastoreFiles.length === 0) {
        showToast('No DataStore files available', 'error');
        return;
    }
    updateFileSelector();
    document.getElementById('addModal').style.display = 'flex';
}

function hideAddModal() {
    document.getElementById('addModal').style.display = 'none';
    document.getElementById('addKey').value = '';
    document.getElementById('addValue').value = '';
    document.getElementById('addType').value = 'String';
}

async function addNewEntry() {
    const fileName = document.getElementById('addFileName').value;
    const key = document.getElementById('addKey').value.trim();
    const value = document.getElementById('addValue').value;
    const type = document.getElementById('addType').value;

    if (!key) {
        showToast('Key is required', 'error');
        return;
    }

    try {
        const response = await fetch('/api/datastore/add', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ fileName, key, value, type })
        });

        const result = await datastoreResponseJson(response, { requireSuccess: true });

        if (result.success) {
            showToast('✓ Entry added successfully', 'success');
            hideAddModal();
            await loadDataStoreData();
            selectFile(fileName);
        } else {
            showToast('✗ ' + (result.error || 'Failed to add entry'), 'error');
        }
    } catch (error) {
        console.error('Error adding entry:', error);
        showToast('✗ ' + (error.message || 'Error adding entry'), 'error');
    }
}

function escapeHtml(text) {
    if (text === null || text === undefined) return '';
    const map = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#039;' };
    return text.toString().replace(/[&<>"']/g, m => map[m]);
}

function showToast(message, type = 'success') {
    const toast = document.createElement('div');
    toast.className = 'ds-toast ' + type;
    toast.textContent = message;
    document.body.appendChild(toast);

    setTimeout(() => {
        toast.style.animation = 'slideOut 0.3s ease';
        setTimeout(() => toast.remove(), 300);
    }, 3000);
}

// Initialize on load
loadDataStoreData();
