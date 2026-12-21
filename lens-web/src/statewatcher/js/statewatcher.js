let autoRefresh = true;
let refreshInterval = null;
let currentEditPath = null;
let currentSearchQuery = '';
let searchTimeout = null;
const expandedNodes = new Set(['grp_screens', 'node-app']);
const lazyCache = new Map(); // path -> fields

const TYPE_ICONS = {
    'Application': '🏠',
    'Activity': '📱',
    'Fragment': '📄',
    'Destination': '🧭',
    'Nav graph': '🗺️',
    'Composable': '🎨',
    'object': '🔷',
    'static': '📌'
};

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

// ==================== Initialization ====================

function init() {
    refreshAll();
    startAutoRefresh();
}

function startAutoRefresh() {
    if (refreshInterval) clearInterval(refreshInterval);
    refreshInterval = setInterval(() => {
        if (autoRefresh && !document.getElementById('editModal').classList.contains('active')) refreshAll();
    }, 2000);
}

function toggleAutoRefresh() {
    autoRefresh = !autoRefresh;
    document.getElementById('toggleSwitch').classList.toggle('active', autoRefresh);
    document.getElementById('autoRefreshToggle').classList.toggle('active', autoRefresh);
}

// ==================== Data Loading ====================

async function refreshAll() {
    await loadTree();
    if (document.getElementById('content-history').classList.contains('active')) loadHistory();
}

async function loadTree() {
    const container = document.getElementById('componentTree');
    try {
        const data = await fetchJson('/api/statewatcher/tree');
        if (!data.success) {
            container.innerHTML = emptyState('⚠️', 'Error Loading State', data.error || 'Unknown error');
            return;
        }
        updateStats(data.summary || {});
        renderTree(data);
        refreshExpandedLazy(container);
    } catch (e) {
        console.error('Error loading tree:', e);
        container.innerHTML = emptyState('⚠️', 'Error Loading', e.message);
    }
}

function updateStats(summary) {
    setText('statActivities', summary.activities ?? 0);
    setText('statFragments', summary.fragments ?? 0);
    setText('statViewModels', summary.viewModels ?? 0);
    setText('statSingletons', summary.singletons ?? 0);
    setText('statFields', summary.fields ?? 0);
}

// ==================== Tree Rendering ====================

function renderTree(data) {
    const container = document.getElementById('componentTree');
    let html = '';

    if (data.application) {
        html += sectionTitle('🏠 Application');
        html += renderComponent(data.application);
    }

    const singletons = data.singletons || [];
    html += renderGroup('grp_singletons', '🧩 Singletons & static state', singletons.length,
        (data.singletonNote ? note(data.singletonNote, 'info') : '') +
        (singletons.length === 0
            ? '<div class="sw-muted">No singletons with state found yet.</div>'
            : singletons.map(renderComponent).join('')));

    const components = data.components || [];
    let screens = '';
    if (data.truncated) {
        screens += note('App has ' + data.totalComponents + ' active screens — showing ' + data.returnedComponents + '.', 'warn');
    }
    screens += components.length === 0
        ? emptyState('📱', 'No Active Screens', 'Open an Activity in your app to see its state here.')
        : components.map(renderComponent).join('');
    html += renderGroup('grp_screens', '📱 Screens', components.length, screens);

    container.innerHTML = html;
    restoreExpandedState(container);
    if (currentSearchQuery && currentSearchQuery.trim().length >= 2) filterTree(currentSearchQuery);
}

function renderGroup(id, title, count, body) {
    return `
        <div class="sw-node sw-group">
            <div class="sw-node-header sw-group-header" onclick="toggleNode('${id}')">
                <span class="sw-expand-icon" id="icon-${id}">▶</span>
                <span class="sw-group-title">${title}</span>
                <span class="sw-count">${count}</span>
            </div>
            <div class="sw-node-children" id="${id}">${body}</div>
        </div>`;
}

function renderComponent(c) {
    const nodeId = 'node-' + sanitize(c.id);
    const icon = TYPE_ICONS[c.type] || '📦';
    const extras = c.intentExtras || {};
    const hasExtras = Object.keys(extras).length > 0;
    const fields = c.fields || [];
    const vms = c.viewModels || [];
    const nav = c.navEntries || [];
    const composables = c.composables || [];
    const fragments = c.childFragments || [];
    const hasChildren = c.lazy ? c.fieldCount > 0
        : (fields.length + vms.length + nav.length + composables.length + fragments.length > 0) || hasExtras || !!c.note;

    const badge = c.lifecycleState
        ? `<span class="sw-node-badge sw-badge-${c.lifecycleState.toLowerCase()}">${escapeHtml(c.lifecycleState)}</span>` : '';
    const subtitle = c.subtitle ? `<span class="sw-node-sub">${escapeHtml(c.subtitle)}</span>` : '';
    const count = c.lazy ? `<span class="sw-count">${c.fieldCount}</span>` : '';
    const showCode = c.className && !['Composable', 'Destination', 'Nav graph'].includes(c.type);
    const codeBtn = showCode
        ? `<button class="sw-code-btn" onclick="event.stopPropagation(); openCodeModal('${escapeAttr(c.className)}', '${escapeAttr(c.name)}')">📄 Code</button>` : '';

    let body = '';
    if (c.lazy) {
        const cached = lazyCache.get(c.id);
        body = cached ? renderFields(cached) : '<div class="sw-muted">Loading…</div>';
    } else {
        if (c.note) body += note(c.note, 'info');
        if (c.fieldsTruncated) body += note(c.fieldCount + ' fields — showing the first ' + fields.length + '.', 'warn');
        if (hasExtras) body += renderExtras(extras, c.type);
        body += renderFields(fields);
        body += vms.map(renderViewModel).join('');
        if (nav.length) body += subSection('🧭 Navigation back stack', nav.map(renderComponent).join(''));
        if (composables.length) body += subSection('🎨 Composable state', composables.map(renderComponent).join(''));
        if (fragments.length) body += subSection('📄 Fragments', fragments.map(renderComponent).join(''));
    }

    const lazyAttr = c.lazy ? ` data-lazy-path="${attr(c.id)}"${lazyCache.has(c.id) ? ' data-loaded="1"' : ''}` : '';
    return `
        <div class="sw-node">
            <div class="sw-node-header" onclick="toggleNode('${nodeId}')">
                <span class="sw-expand-icon ${hasChildren ? '' : 'hidden'}" id="icon-${nodeId}">▶</span>
                <span class="sw-node-icon">${icon}</span>
                <span class="sw-node-name">${escapeHtml(c.name)}</span>
                <span class="sw-node-type">${escapeHtml(c.type)}</span>
                ${subtitle}${badge}${count}${codeBtn}
            </div>
            <div class="sw-node-children" id="${nodeId}"${lazyAttr}>${body}</div>
        </div>`;
}

function renderViewModel(vm) {
    const nodeId = 'node-' + sanitize(vm.id);
    const fields = vm.fields || [];
    const codeBtn = vm.className
        ? `<button class="sw-code-btn" onclick="event.stopPropagation(); openCodeModal('${escapeAttr(vm.className)}', '${escapeAttr(vm.name)}')">📄 Code</button>` : '';
    const sharedHint = vm.name.includes(',') ? '<span class="sw-node-sub">⚠️ same instance</span>' : '';
    return `
        <div class="sw-node">
            <div class="sw-node-header" onclick="toggleNode('${nodeId}')">
                <span class="sw-expand-icon ${fields.length ? '' : 'hidden'}" id="icon-${nodeId}">▶</span>
                <span class="sw-node-icon">🧩</span>
                <span class="sw-node-name">${escapeHtml(vm.name)}</span>
                <span class="sw-node-type">ViewModel</span>
                ${sharedHint}${codeBtn}
            </div>
            <div class="sw-node-children" id="${nodeId}">
                ${vm.fieldsTruncated ? note(vm.fieldCount + ' fields — showing the first ' + fields.length + '.', 'warn') : ''}
                ${renderFields(fields)}
            </div>
        </div>`;
}

function renderExtras(extras, type) {
    const label = type === 'Activity' ? '📨 Intent data' : '📦 Arguments';
    let html = `<div class="sw-extras"><div class="sw-extras-title">${label}</div>`;
    for (const key of Object.keys(extras)) {
        const internal = key.startsWith('_');
        html += `<div class="sw-field">
            <span class="sw-field-name" style="color:${internal ? '#888' : '#BB86FC'}">${escapeHtml(internal ? key.substring(1) : key)}</span>
            <span class="sw-field-separator">=</span>
            <span class="sw-field-value str-val">${escapeHtml(extras[key])}</span>
        </div>`;
    }
    return html + '</div>';
}

function renderFields(fields) {
    if (!fields || fields.length === 0) return '';
    return fields.map(f => f.isExpandable ? renderExpandableField(f) : renderLeafField(f)).join('');
}

function renderExpandableField(field) {
    const nodeId = 'node-' + sanitize(field.fieldPath);
    const children = field.children || [];
    const isLazy = children.length === 0;
    const cached = isLazy ? lazyCache.get(field.fieldPath) : null;
    let body;
    if (!isLazy) {
        body = (field.childrenTruncated ? note(field.childCount + ' items — showing the first ' + children.length + '.', 'warn') : '')
            + renderFields(children);
    } else {
        body = cached ? renderFields(cached) : '<div class="sw-muted">Loading…</div>';
    }
    const lazyAttr = isLazy ? ` data-lazy-path="${attr(field.fieldPath)}"${cached ? ' data-loaded="1"' : ''}` : '';
    return `
        <div class="sw-node">
            <div class="sw-node-header" onclick="toggleNode('${nodeId}')">
                <span class="sw-expand-icon" id="icon-${nodeId}">▶</span>
                ${staticBadge(field)}
                <span class="sw-field-name">${fieldNameHtml(field.name)}</span>
                <span class="sw-field-type">${escapeHtml(field.type)}</span>
                ${field.value ? '<span class="sw-field-separator">=</span><span class="sw-field-value">' + escapeHtml(field.value) + '</span>' : ''}
            </div>
            <div class="sw-node-children" id="${nodeId}"${lazyAttr}>${body}</div>
        </div>`;
}

function renderLeafField(field) {
    const editBtn = field.isEditable
        ? `<button class="sw-edit-btn" onclick="event.stopPropagation(); openEditModal('${escapeAttr(field.fieldPath)}', '${escapeAttr(field.name)}', '${escapeAttr(field.type)}', '${escapeAttr(field.value ?? '')}')">✏️ Edit</button>` : '';
    return `
        <div class="sw-field" id="field-${sanitize(field.fieldPath)}">
            ${staticBadge(field)}
            <span class="sw-field-name">${fieldNameHtml(field.name)}</span>
            <span class="sw-field-type">${escapeHtml(field.type)}</span>
            <span class="sw-field-separator">=</span>
            <span class="sw-field-value ${getValueClass(field)}">${formatValue(field)}</span>
            ${editBtn}
        </div>`;
}

function staticBadge(field) {
    return field.isStatic ? '<span class="sw-static-badge">static</span>' : '';
}

function sectionTitle(text) {
    return `<div class="sw-section-title">${text}</div>`;
}

function subSection(title, body) {
    return `<div class="sw-subsection"><div class="sw-subsection-title">${title}</div>${body}</div>`;
}

function note(text, kind) {
    return `<div class="sw-note ${kind}">${kind === 'warn' ? '⚠️ ' : 'ℹ️ '}${escapeHtml(text)}</div>`;
}

function emptyState(icon, title, text) {
    return `<div class="sw-empty"><div class="icon">${icon}</div><h3>${escapeHtml(title)}</h3><p>${escapeHtml(text)}</p></div>`;
}

// ==================== Expand / Lazy loading ====================

function toggleNode(nodeId) {
    const children = document.getElementById(nodeId);
    const icon = document.getElementById('icon-' + nodeId);
    if (!children) return;
    const expanded = children.classList.toggle('expanded');
    if (icon) icon.classList.toggle('expanded', expanded);
    if (expanded) {
        expandedNodes.add(nodeId);
        if (children.dataset.lazyPath && children.dataset.loaded !== '1') loadLazy(children);
    } else {
        expandedNodes.delete(nodeId);
    }
}

async function loadLazy(el) {
    const path = el.dataset.lazyPath;
    if (!path || el.dataset.loading === '1') return;
    el.dataset.loading = '1';
    try {
        const data = await fetchJson('/api/statewatcher/expand?path=' + encodeURIComponent(path));
        if (!data.success) {
            el.innerHTML = note(data.error || 'Unable to load', 'warn');
            return;
        }
        lazyCache.set(path, data.fields);
        el.innerHTML = data.fields.length ? renderFields(data.fields) : '<div class="sw-muted">No fields</div>';
        el.dataset.loaded = '1';
        restoreExpandedState(el);
        refreshExpandedLazy(el);
    } catch (e) {
        el.innerHTML = note('Error: ' + e.message, 'warn');
    } finally {
        delete el.dataset.loading;
    }
}

/** Re-fetch expanded lazy nodes so their values stay live. */
function refreshExpandedLazy(scope) {
    scope.querySelectorAll('[data-lazy-path]').forEach(el => {
        if (expandedNodes.has(el.id)) loadLazy(el);
    });
}

function restoreExpandedState(scope) {
    for (const nodeId of expandedNodes) {
        const children = scope.querySelector('#' + CSS.escape(nodeId)) || (scope.id === nodeId ? scope : null);
        if (!children) continue;
        children.classList.add('expanded');
        const icon = document.getElementById('icon-' + nodeId);
        if (icon) icon.classList.add('expanded');
    }
}

// ==================== Tabs ====================

function switchTab(tab) {
    document.querySelectorAll('.sw-tab').forEach(t => t.classList.remove('active'));
    document.querySelectorAll('.sw-tab-content').forEach(c => c.classList.remove('active'));
    document.getElementById('tab-' + tab).classList.add('active');
    document.getElementById('content-' + tab).classList.add('active');
    if (tab === 'history') loadHistory();
}

// ==================== Edit Modal ====================

function openEditModal(path, name, type, currentValue) {
    currentEditPath = path;
    document.getElementById('modalTitle').textContent = '✏️ Edit: ' + name;
    document.getElementById('modalFieldInfo').innerHTML = `
        <div><span class="name">${escapeHtml(name)}</span> : <span class="type">${escapeHtml(type)}</span></div>
        <div style="margin-top: 6px;">Current: <span class="current">${escapeHtml(currentValue)}</span></div>`;
    const input = document.getElementById('modalInput');
    input.value = currentValue;
    document.getElementById('editModal').classList.add('active');
    setTimeout(() => { input.focus(); input.select(); }, 100);
}

function closeEditModal() {
    document.getElementById('editModal').classList.remove('active');
    currentEditPath = null;
}

async function confirmEdit() {
    if (!currentEditPath) return;
    const value = document.getElementById('modalInput').value;
    try {
        const result = await fetchJson('/api/statewatcher/edit', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ path: currentEditPath, value })
        });
        if (result.success) {
            showToast('✅ ' + result.message);
            closeEditModal();
            setTimeout(refreshAll, 300);
        } else {
            showToast('❌ ' + result.message, 'error');
        }
    } catch (e) {
        showToast('❌ Error: ' + e.message, 'error');
    }
}

document.addEventListener('keydown', e => {
    const editOpen = document.getElementById('editModal').classList.contains('active');
    if (e.key === 'Enter' && editOpen) confirmEdit();
    if (e.key === 'Escape') {
        closeEditModal();
        closeCodeModal();
    }
});

// ==================== Code Modal ====================

async function openCodeModal(className, displayName) {
    const body = document.getElementById('codeModalBody');
    document.getElementById('codeModalTitle').textContent = '📄 ' + (displayName || className.split('.').pop());
    body.innerHTML = '<div class="sw-code-loading">⏳ Loading code skeleton...</div>';
    document.getElementById('codeModal').classList.add('active');
    try {
        const data = await fetchJson('/api/statewatcher/code?className=' + encodeURIComponent(className));
        body.innerHTML = data.success
            ? '<pre class="sw-code-content">' + syntaxHighlightCode(escapeHtml(data.skeleton)) + '</pre>'
            : '<div class="sw-code-error">❌ ' + escapeHtml(data.message || data.error || 'Failed to load code') + '</div>';
    } catch (e) {
        body.innerHTML = '<div class="sw-code-error">❌ Error: ' + escapeHtml(e.message) + '</div>';
    }
}

function closeCodeModal() {
    document.getElementById('codeModal').classList.remove('active');
}

function copyCodeToClipboard() {
    const pre = document.querySelector('#codeModalBody .sw-code-content');
    if (!pre) return;
    navigator.clipboard.writeText(pre.textContent)
        .then(() => showToast('✅ Copied to clipboard'))
        .catch(() => showToast('❌ Copy failed', 'error'));
}

function syntaxHighlightCode(code) {
    return code
        .replace(/\b(package|import|class|object|interface|fun|val|var|constructor|init|companion|private|public|protected|internal|open|abstract|override|lateinit|suspend|inline|data|sealed|enum|annotation|typealias|by|where|in|out|is|as|throw|return|if|else|when|for|while|do|try|catch|finally|break|continue|this|super|null|true|false)\b/g, '<span class="kw">$1</span>')
        .replace(/\b(String|Int|Long|Float|Double|Boolean|Char|Byte|Short|Unit|Any|Nothing|List|Map|Set|Array|MutableList|MutableMap|MutableSet|Flow|StateFlow|LiveData|MutableStateFlow|SharedFlow|ViewModel|Activity|Fragment|Context|Bundle|Intent)\b/g, '<span class="type">$1</span>')
        .replace(/@\w+(?:\([^)]*\))?/g, '<span class="ann">$&</span>')
        .replace(/"(?:[^"\\]|\\.)*"/g, '<span class="str">$&</span>')
        .replace(/\b\d+(?:\.\d+)?\b/g, '<span class="num">$&</span>')
        .replace(/\/\/.*$/gm, '<span class="comment">$&</span>')
        .replace(/\b([a-z_]\w*)\s*\(/g, '<span class="fn">$1</span>(')
        .replace(/\b(val|var)\s+([a-zA-Z_]\w*)/g, '$1 <span class="prop">$2</span>');
}

// ==================== History ====================

async function loadHistory() {
    try {
        const data = await fetchJson('/api/statewatcher/history?limit=100');
        if (data.success) renderHistory(data.history);
    } catch (e) {
        console.error('Error loading history:', e);
    }
}

function renderHistory(history) {
    const container = document.getElementById('historyContainer');
    if (!history || history.length === 0) {
        container.innerHTML = emptyState('📜', 'No State Changes Yet',
            'Changes to StateFlow, LiveData and Compose State inside ViewModels appear here while this page is open.');
        return;
    }
    let html = '<div style="overflow-x:auto;"><table class="sw-history">';
    html += '<tr><th>Time</th><th>ViewModel</th><th>Field</th><th>Old</th><th></th><th>New</th></tr>';
    for (const h of history) {
        html += `<tr>
            <td class="muted">${escapeHtml(h.time)}</td>
            <td class="vm">${escapeHtml(h.viewModel)}</td>
            <td class="field">${escapeHtml(h.field)} <span class="muted">${escapeHtml(h.type)}</span></td>
            <td class="old">${escapeHtml(h.oldValue)}</td>
            <td class="muted">→</td>
            <td class="new">${escapeHtml(h.newValue)}</td>
        </tr>`;
    }
    container.innerHTML = html + '</table></div>';
}

async function clearHistory() {
    try {
        await fetchJson('/api/statewatcher/history/clear', { method: 'POST' });
        showToast('History cleared');
        loadHistory();
    } catch (e) {
        console.error('Error clearing history:', e);
        showToast('❌ Clear failed: ' + e.message, 'error');
    }
}

// ==================== Search ====================

function debounceSearch(query) {
    clearTimeout(searchTimeout);
    currentSearchQuery = query;
    searchTimeout = setTimeout(() => filterTree(query), 200);
}

function filterTree(query) {
    const tree = document.getElementById('componentTree');
    tree.querySelectorAll('.sw-search-highlight').forEach(el => el.replaceWith(el.textContent));

    if (!query || query.trim().length < 2) {
        tree.querySelectorAll('.sw-node, .sw-field, .sw-subsection').forEach(el => {
            el.style.display = '';
            el.classList.remove('sw-search-match');
        });
        tree.querySelectorAll('.sw-node-children').forEach(el => {
            const expanded = expandedNodes.has(el.id);
            el.classList.toggle('expanded', expanded);
            const icon = document.getElementById('icon-' + el.id);
            if (icon) icon.classList.toggle('expanded', expanded);
        });
        return;
    }

    const q = query.toLowerCase().trim();
    tree.querySelectorAll('.sw-node, .sw-subsection').forEach(el => el.style.display = 'none');
    tree.querySelectorAll('.sw-field').forEach(el => {
        el.style.display = 'none';
        el.classList.remove('sw-search-match');
    });

    const reveal = el => {
        let parent = el.parentElement;
        while (parent && parent !== tree) {
            if (parent.classList.contains('sw-node') || parent.classList.contains('sw-subsection')) parent.style.display = '';
            if (parent.classList.contains('sw-node-children')) {
                parent.classList.add('expanded');
                const icon = document.getElementById('icon-' + parent.id);
                if (icon) icon.classList.add('expanded');
            }
            parent = parent.parentElement;
        }
    };

    tree.querySelectorAll('.sw-field').forEach(field => {
        if (field.textContent.toLowerCase().includes(q)) {
            field.style.display = '';
            field.classList.add('sw-search-match');
            highlightText(field, q);
            reveal(field);
        }
    });

    tree.querySelectorAll('.sw-node-header').forEach(header => {
        if (!header.textContent.toLowerCase().includes(q)) return;
        const node = header.closest('.sw-node');
        if (!node) return;
        node.style.display = '';
        node.querySelectorAll('.sw-node, .sw-field, .sw-subsection').forEach(child => child.style.display = '');
        highlightText(header, q);
        reveal(node);
    });
}

function highlightText(element, query) {
    element.querySelectorAll('.sw-field-name, .sw-field-type, .sw-field-value, .sw-node-name, .sw-node-type, .sw-node-sub').forEach(span => {
        const text = span.textContent;
        const idx = text.toLowerCase().indexOf(query);
        if (idx < 0) return;
        span.innerHTML = escapeHtml(text.substring(0, idx))
            + '<span class="sw-search-highlight">' + escapeHtml(text.substring(idx, idx + query.length)) + '</span>'
            + escapeHtml(text.substring(idx + query.length));
    });
}

// ==================== Export ====================

async function exportSnapshot() {
    try {
        showToast('Exporting snapshot...', 'info');
        const data = await fetchJson('/api/statewatcher/export');
        const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
        const a = document.createElement('a');
        a.href = URL.createObjectURL(blob);
        a.download = 'state_snapshot_' + Date.now() + '.json';
        a.click();
        showToast('✅ Snapshot exported!');
    } catch (e) {
        showToast('❌ Export failed: ' + e.message, 'error');
    }
}

// ==================== Helpers ====================

function getValueClass(field) {
    const type = (field.type || '').replace('?', '');
    if (field.value === 'null' || field.value === null) return 'null-val';
    if (type === 'Boolean') return 'bool-val';
    if (['Int', 'Long', 'Float', 'Double', 'Short', 'Byte'].includes(type)) return 'num-val';
    if (type === 'String') return 'str-val';
    return '';
}

function formatValue(field) {
    if (field.value === null || field.value === 'null') return 'null';
    if (field.type === 'String') return '"' + escapeHtml(field.value) + '"';
    return escapeHtml(field.value);
}

function sanitize(id) {
    return String(id).replace(/[^a-zA-Z0-9]/g, '_');
}

function setText(id, value) {
    const el = document.getElementById(id);
    if (el) el.textContent = value;
}

function escapeHtml(text) {
    if (text === null || text === undefined) return '';
    const div = document.createElement('div');
    div.textContent = String(text);
    return div.innerHTML;
}

function attr(text) {
    return String(text).replace(/&/g, '&amp;').replace(/"/g, '&quot;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
}

function escapeAttr(text) {
    if (text === null || text === undefined) return '';
    return String(text).replace(/\\/g, '\\\\').replace(/'/g, "\\'").replace(/"/g, '&quot;').replace(/\n/g, '\\n');
}

function showToast(message, type = 'success') {
    document.querySelector('.sw-toast')?.remove();
    const toast = document.createElement('div');
    toast.className = 'sw-toast ' + type;
    toast.textContent = message;
    document.body.appendChild(toast);
    setTimeout(() => {
        toast.style.opacity = '0';
        toast.style.transform = 'translateY(20px)';
        toast.style.transition = 'all 0.3s';
        setTimeout(() => toast.remove(), 300);
    }, 2500);
}

init();


/** "requestCount · remember · line 62" → bold variable name + muted origin. */
function fieldNameHtml(name) {
    const text = String(name ?? '');
    const cut = text.indexOf(' \u00b7 ');
    if (cut < 0) return escapeHtml(text);
    return `${escapeHtml(text.substring(0, cut))}<span class="sw-field-origin">${escapeHtml(text.substring(cut))}</span>`;
}
