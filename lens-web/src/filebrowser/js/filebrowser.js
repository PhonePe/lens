// File Browser — app storage always; device storage after the user grants permission.
(function () {
    'use strict';

    let currentPath = '';
    let parentPath = '';
    let currentFiles = [];
    let locations = [];
    let pendingPath = '';          // path waiting for permission
    let permissionPoll = null;

    const $ = (id) => document.getElementById(id);

    // ---------- init ----------

    async function init() {
        await loadLocations();
        const fromHash = decodeURIComponent(location.hash.replace(/^#/, ''));
        const start = fromHash || (locations[0] && locations[0].path) || '';
        loadFiles(start);
    }

    async function loadLocations() {
        try {
            const data = await getJson('/api/files/locations');
            locations = data.locations || [];
            renderLocations();
        } catch (e) {
            $('locations').innerHTML = '';
        }
    }

    function renderLocations() {
        $('locations').innerHTML = locations.map((loc, i) => {
            const active = currentPath && (currentPath === loc.path || currentPath.startsWith(loc.path + '/'));
            const lock = loc.requiresPermission && !loc.accessible ? ' <span class="fb-lock" title="Permission required">🔒</span>' : '';
            return '<button class="fb-location' + (active ? ' active' : '') + '" data-location="' + i + '" title="' +
                escapeAttr(loc.path) + '">' + loc.icon + ' ' + escapeHtml(loc.label) + lock + '</button>';
        }).join('');
    }

    // ---------- listing ----------

    async function loadFiles(path) {
        stopPermissionPoll();
        showMessage('⏳', 'Loading…', '');
        let data;
        try {
            data = await getJson('/api/files/list?path=' + encodeURIComponent(path));
        } catch (e) {
            showMessage('⚠️', 'Could not reach the app', 'Make sure the app is running and Lens is connected.');
            return;
        }

        if (!data.success) {
            if (data.code === 'permission_required') {
                pendingPath = data.path || path;
                setPath(pendingPath, '');
                showPermissionGate(data.permission || {});
                return;
            }
            showMessage('⚠️', 'Can’t open this folder', data.error || 'Unknown error');
            return;
        }

        setPath(data.currentPath, data.parentPath);
        currentFiles = data.files || [];
        $('fileCount').textContent = currentFiles.length;
        renderFiles();
        loadStorageInfo(data.currentPath);
    }

    function setPath(path, parent) {
        currentPath = path;
        parentPath = parent || '';
        $('currentPath').textContent = path;
        $('btnUp').disabled = !parentPath;
        if (location.hash.replace(/^#/, '') !== encodeURIComponent(path)) {
            history.replaceState(null, '', '#' + encodeURIComponent(path));
        }
        renderLocations();
    }

    function renderFiles() {
        if (!currentFiles.length) {
            showMessage('📭', 'Empty folder', 'Nothing here yet — drop a file above to upload.');
            return;
        }
        $('fileList').innerHTML = currentFiles.map((file, i) => {
            const meta = file.isDirectory
                ? (file.childCount >= 0 ? file.childCount + ' item' + (file.childCount === 1 ? '' : 's') : 'folder')
                : formatBytes(file.size);
            const actions = [];
            if (!file.isDirectory && file.canRead) actions.push('<button class="fb-action-btn" data-download="' + i + '" title="Download">⬇️</button>');
            if (file.canWrite) actions.push('<button class="fb-action-btn danger" data-delete="' + i + '" title="Delete">🗑️</button>');
            return '<div class="fb-file-item' + (file.isDirectory ? ' folder' : '') + '" data-open="' + i + '">' +
                '<div class="fb-file-icon">' + fileIcon(file) + '</div>' +
                '<div class="fb-file-info"><div class="fb-file-name">' + escapeHtml(file.name) + '</div>' +
                '<div class="fb-file-meta"><span>' + meta + '</span><span>' + formatDate(file.lastModified) + '</span></div></div>' +
                '<div class="fb-file-actions">' + actions.join('') + '</div></div>';
        }).join('');
    }

    async function loadStorageInfo(path) {
        try {
            const data = await getJson('/api/files/storage-info?path=' + encodeURIComponent(path));
            if (!data.success) return;
            const pct = Math.round(data.usedSpace * 100 / data.totalSpace);
            $('statTotal').textContent = formatBytes(data.totalSpace);
            $('statUsed').textContent = formatBytes(data.usedSpace);
            $('statAvailable').textContent = formatBytes(data.availableSpace);
            $('statUsage').textContent = pct + '%';
            $('storageBarFill').style.width = pct + '%';
        } catch (_) { /* stats are best effort */ }
    }

    // ---------- permission gate ----------

    function showPermissionGate(permission, waiting, info) {
        $('fileCount').textContent = '0';
        const name = permission.permission === 'MANAGE_EXTERNAL_STORAGE' ? '“All files access”' : 'Storage';
        let body;
        let actions = '';

        if (!permission.declared) {
            body = '<p>Device storage needs the <code>' + escapeHtml(permission.permission || 'storage') + '</code> permission, but this app doesn’t declare it. ' +
                'Add this to the app’s <strong>debug</strong> <code>AndroidManifest.xml</code>, rebuild, and reopen this page:</p>' +
                '<pre class="fb-snippet">' + escapeHtml(permission.manifestSnippet || '') + '</pre>';
            actions = '<button class="fb-btn" data-perm="recheck">🔄 Check again</button>';
        } else if (waiting) {
            body = '<p>' + escapeHtml(info || 'Waiting for you to allow access on the device…') + '</p>' +
                '<p class="fb-gate-hint"><span class="fb-spinner"></span> This page checks automatically and opens the folder as soon as access is granted.</p>';
            actions = '<button class="fb-btn" data-perm="recheck">🔄 Check now</button>';
            if (permission.mode === 'dialog') {
                actions += '<button class="fb-btn ghost" data-perm="settings">⚙️ Open app settings instead</button>';
            }
        } else {
            body = '<p>You don’t have permission to browse device storage yet. Tap the button and a ' +
                (permission.mode === 'settings' ? name + ' settings screen' : 'permission dialog') +
                ' will open on the device — allow it there.</p>' +
                (permission.appInForeground ? '' : '<p class="fb-gate-warn">⚠️ The app isn’t in the foreground. Open it on the device first so Android can show the prompt.</p>');
            actions = '<button class="fb-btn primary" data-perm="request">📱 Allow on device</button>' +
                '<button class="fb-btn ghost" data-perm="recheck">🔄 I’ve allowed it — check again</button>';
        }

        $('fileList').innerHTML =
            '<div class="fb-gate">' +
            '<div class="fb-gate-icon">🔒</div>' +
            '<h3>' + (permission.declared === false ? 'Permission not declared' : 'Permission needed for device storage') + '</h3>' +
            body +
            '<div class="fb-gate-actions">' + actions + '</div>' +
            '<p class="fb-gate-hint">App data, databases, shared prefs and cache are always available — pick them above.</p>' +
            '</div>';
    }

    async function requestPermission(appSettings) {
        const result = await postJson('/api/files/request-permission', { appSettings: !!appSettings });
        toast(result.message || (result.success ? 'Prompt opened on device' : 'Could not open the prompt'), result.success ? 'info' : 'error');
        const status = await getJson('/api/files/permission-status').catch(() => ({}));
        if (!result.success) { showPermissionGate(status); return; }
        let info = result.message;
        if (result.mayBeBlocked) info += '. If no dialog appeared, the permission was denied permanently — use “Open app settings”.';
        showPermissionGate(status, true, info);
        startPermissionPoll();
    }

    function startPermissionPoll() {
        stopPermissionPoll();
        const deadline = Date.now() + 2 * 60 * 1000;
        permissionPoll = setInterval(async () => {
            if (Date.now() > deadline) { stopPermissionPoll(); return; }
            const status = await getJson('/api/files/permission-status').catch(() => null);
            if (status && status.granted) onPermissionGranted();
        }, 2000);
    }

    function stopPermissionPoll() {
        if (permissionPoll) clearInterval(permissionPoll);
        permissionPoll = null;
    }

    async function recheckPermission() {
        const status = await getJson('/api/files/permission-status').catch(() => null);
        if (status && status.granted) {
            onPermissionGranted();
        } else {
            toast('Still not granted', 'warning');
            showPermissionGate(status || {}, !!permissionPoll);
        }
    }

    async function onPermissionGranted() {
        stopPermissionPoll();
        toast('✅ Access granted — loading device storage');
        await loadLocations();
        loadFiles(pendingPath || currentPath);
    }

    // ---------- actions ----------

    document.addEventListener('click', (event) => {
        const el = event.target.closest('[data-location], [data-open], [data-download], [data-delete], [data-perm], #btnUp, #btnRefresh, #copyPathBtn, #uploadZone');
        if (!el) return;

        if (el.dataset.download !== undefined) {
            event.stopPropagation();
            const file = currentFiles[Number(el.dataset.download)];
            window.location.href = '/api/files/download?path=' + encodeURIComponent(file.path);
            toast('Download started', 'info');
        } else if (el.dataset.delete !== undefined) {
            event.stopPropagation();
            deleteFile(currentFiles[Number(el.dataset.delete)]);
        } else if (el.dataset.open !== undefined) {
            const file = currentFiles[Number(el.dataset.open)];
            if (file.isDirectory) loadFiles(file.path);
        } else if (el.dataset.location !== undefined) {
            loadFiles(locations[Number(el.dataset.location)].path);
        } else if (el.dataset.perm === 'request') {
            requestPermission(false);
        } else if (el.dataset.perm === 'settings') {
            requestPermission(true);
        } else if (el.dataset.perm === 'recheck') {
            recheckPermission();
        } else if (el.id === 'btnUp') {
            if (parentPath) loadFiles(parentPath);
        } else if (el.id === 'btnRefresh') {
            loadFiles(pendingPath && !currentFiles.length ? pendingPath : currentPath);
        } else if (el.id === 'copyPathBtn') {
            navigator.clipboard.writeText(currentPath)
                .then(() => toast('Path copied'))
                .catch(() => toast('Failed to copy', 'error'));
        } else if (el.id === 'uploadZone') {
            $('fileInput').click();
        }
    });

    async function deleteFile(file) {
        if (!confirm('Delete ' + (file.isDirectory ? 'folder' : 'file') + ' “' + file.name + '”?')) return;
        const body = new URLSearchParams();
        body.append('path', file.path);
        try {
            const data = await getJson('/api/files/delete', {
                method: 'POST',
                headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
                body
            });
            toast(data.success ? data.message : (data.error || 'Failed to delete'), data.success ? 'success' : 'error');
            if (data.success) loadFiles(currentPath);
        } catch (_) {
            toast('Failed to delete', 'error');
        }
    }

    // ---------- upload ----------

    const uploadZone = $('uploadZone');
    const fileInput = $('fileInput');
    uploadZone.addEventListener('dragover', (e) => { e.preventDefault(); uploadZone.classList.add('dragover'); });
    uploadZone.addEventListener('dragleave', () => uploadZone.classList.remove('dragover'));
    uploadZone.addEventListener('drop', (e) => {
        e.preventDefault();
        uploadZone.classList.remove('dragover');
        if (e.dataTransfer.files.length) uploadFile(e.dataTransfer.files[0]);
    });
    fileInput.addEventListener('change', () => { if (fileInput.files.length) uploadFile(fileInput.files[0]); });

    async function uploadFile(file) {
        const form = new FormData();
        form.append('file', file);
        toast('Uploading ' + file.name + '…', 'info');
        try {
            const data = await getJson('/api/files/upload?path=' + encodeURIComponent(currentPath), { method: 'POST', body: form });
            toast(data.success ? data.message : (data.error || 'Upload failed'), data.success ? 'success' : 'error');
            fileInput.value = '';
            if (data.success) loadFiles(currentPath);
        } catch (_) {
            toast('Upload failed', 'error');
        }
    }

    // ---------- utils ----------

    async function getJson(url, init = {}) {
        const res = await fetch(url, { ...init, cache: 'no-store' });
        let data;
        try {
            data = await res.json();
        } catch {
            data = null;
        }
        if (!res.ok) {
            throw new Error(data?.error || data?.message || `Request failed (${res.status})`);
        }
        if (!data || typeof data !== 'object' || Array.isArray(data)) {
            throw new Error('Invalid Files API response');
        }
        return data;
    }

    async function postJson(url, body) {
        try {
            return await getJson(url, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(body || {})
            });
        } catch (e) {
            return { success: false, message: e.message };
        }
    }

    function showMessage(icon, title, message) {
        $('fileList').innerHTML = '<div class="fb-empty"><div class="icon">' + icon + '</div><h3>' +
            escapeHtml(title) + '</h3><p>' + escapeHtml(message || '') + '</p></div>';
    }

    function fileIcon(file) {
        if (file.isDirectory) return '📁';
        const ext = file.name.split('.').pop().toLowerCase();
        const icons = {
            jpg: '🖼️', jpeg: '🖼️', png: '🖼️', gif: '🖼️', webp: '🖼️', svg: '🖼️',
            mp4: '🎬', mkv: '🎬', mov: '🎬', webm: '🎬', mp3: '🎵', wav: '🎵', ogg: '🎵',
            pdf: '📕', txt: '📄', md: '📄', log: '📄', json: '📋', xml: '📋', csv: '📊',
            zip: '📦', gz: '📦', tar: '📦', apk: '📱',
            db: '🗄️', sqlite: '🗄️', 'db-wal': '🗄️', 'db-shm': '🗄️', preferences_pb: '⚙️'
        };
        return icons[ext] || '📄';
    }

    function formatBytes(bytes) {
        if (!bytes) return '0 B';
        const units = ['B', 'KB', 'MB', 'GB', 'TB'];
        const i = Math.min(units.length - 1, Math.floor(Math.log(bytes) / Math.log(1024)));
        return (bytes / Math.pow(1024, i)).toFixed(i === 0 ? 0 : 1) + ' ' + units[i];
    }

    function formatDate(ts) {
        if (!ts) return '';
        return new Date(ts).toLocaleString('en-GB', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
    }

    function toast(message, type) {
        document.querySelectorAll('.fb-toast').forEach(t => t.remove());
        const el = document.createElement('div');
        el.className = 'fb-toast' + (type && type !== 'success' ? ' ' + type : '');
        el.textContent = message;
        document.body.appendChild(el);
        setTimeout(() => { el.style.opacity = '0'; setTimeout(() => el.remove(), 300); }, 3000);
    }

    function escapeHtml(text) {
        return String(text == null ? '' : text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
    }

    function escapeAttr(text) {
        return escapeHtml(text).replace(/"/g, '&quot;');
    }

    init();
})();
