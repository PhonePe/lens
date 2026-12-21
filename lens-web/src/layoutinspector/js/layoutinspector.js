(() => {
    const state = {
        snapshot: null,
        flat: [],
        visibleRoots: [],
        visibleFlat: [],
        selected: null,
        highlightBounds: null,
        sideTab: 'properties',
        expanded: new Set(),
        imageUrl: null,
        timer: null,
        warmupTimer: null,
        warmupActive: false,
        warmupRetries: 0,
        loading: false,
        history: [],
        historyCursor: 0,
        issueCache: null,
        contrastIssues: [],
        openFixes: new Set(),
        walkOpen: false,
        vision: 'none',
        threeD: false,
        rotationX: 12,
        rotationY: -38,
        zoom: 1,
        layerSpacing: 30,
        maxLayerLevel: 0,
        pointerDown: false,
        dragMoved: false,
        dragLastX: 0,
        dragLastY: 0
    };

    const DEFAULT_ROTATION_X = 12;
    const DEFAULT_ROTATION_Y = -38;
    const MAX_3D_LAYERS = 2000;

    const ISSUE_KINDS = {
        label: { icon: '🏷️', title: 'missing label', tip: 'Add a contentDescription (or Modifier.semantics { contentDescription = … }) so screen readers can describe it.' },
        touch: { icon: '👆', title: 'small touch target', tip: 'Make the clickable area at least 48 × 48dp, e.g. Modifier.minimumInteractiveComponentSize().' },
        contrast: { icon: '🌗', title: 'low contrast', tip: 'Use a text colour with at least 4.5:1 contrast against its background (3:1 for large text).' },
        textSize: { icon: '🔤', title: 'small text', tip: 'Use 12sp or larger so the text stays readable.' },
        nested: { icon: '🪆', title: 'nested clickable', tip: 'Avoid clickable elements inside other clickable elements; TalkBack may not reach the inner one.' },
        tag: { icon: '🔖', title: 'duplicate test tag', tip: 'Give each element a unique testTag so UI tests can find it.' },
        other: { icon: '⚠️', title: 'other', tip: '' }
    };

    const byId = id => document.getElementById(id);
    const status = byId('statusText');
    const statusBar = status.closest('.li-status');

    // ---------- helpers ----------

    function setStatus(message, type = '') {
        status.textContent = message;
        statusBar.classList.remove('ready', 'error');
        if (type) statusBar.classList.add(type);
    }

    async function readJsonResponse(response) {
        let data;
        try {
            data = await response.json();
        } catch {
            data = null;
        }
        if (!response.ok) {
            throw new Error(data?.error || data?.message || `Request failed (${response.status})`);
        }
        if (!data || typeof data !== 'object' || Array.isArray(data)) {
            throw new Error('Invalid Layout Inspector API response');
        }
        return data;
    }

    function escapeHtml(value) {
        return String(value ?? '')
            .replaceAll('&', '&amp;')
            .replaceAll('<', '&lt;')
            .replaceAll('>', '&gt;')
            .replaceAll('"', '&quot;');
    }

    function flatten(nodes, depth = 0, result = []) {
        for (const node of nodes || []) {
            result.push({ node, depth });
            flatten(node.children, depth + 1, result);
        }
        return result;
    }

    function width(node) {
        return Math.max(0, (node.bounds?.right || 0) - (node.bounds?.left || 0));
    }

    function height(node) {
        return Math.max(0, (node.bounds?.bottom || 0) - (node.bounds?.top || 0));
    }

    function toDp(px) {
        const value = px / (state.snapshot?.density || 1);
        return Number.isInteger(value) ? String(value) : value.toFixed(1);
    }

    function clamp(value, min, max) {
        return Math.max(min, Math.min(max, value));
    }

    function area(bounds) {
        return Math.max(0, bounds.right - bounds.left) * Math.max(0, bounds.bottom - bounds.top);
    }

    function overlapRatio(a, b) {
        const left = Math.max(a.left, b.left);
        const top = Math.max(a.top, b.top);
        const right = Math.min(a.right, b.right);
        const bottom = Math.min(a.bottom, b.bottom);
        const intersection = Math.max(0, right - left) * Math.max(0, bottom - top);
        const union = area(a) + area(b) - intersection;
        return union > 0 ? intersection / union : 0;
    }

    function cleanText(value) {
        let text = String(value ?? '').trim();
        if (text.startsWith('[') && text.endsWith(']')) text = text.slice(1, -1).trim();
        if (text.length >= 2 && text.startsWith('"') && text.endsWith('"')) text = text.slice(1, -1);
        return text === 'null' ? '' : text;
    }

    function parseSp(value) {
        const match = String(value ?? '').match(/(-?\d+(?:\.\d+)?)\s*\.?\s*sp/i);
        return match ? parseFloat(match[1]) : null;
    }

    // ---------- tree data ----------

    function visibleNodes(nodes, showFramework) {
        return (nodes || []).flatMap(node => {
            const children = visibleNodes(node.children, showFramework);
            if (showFramework || !node.system) return [{ ...node, children }];
            return children;
        });
    }

    function editableNodes(nodes) {
        return (nodes || []).flatMap(node => {
            const children = editableNodes(node.children);
            return isUsefulEdit(node) || children.length ? [{ ...node, children }] : [];
        });
    }

    // Containers like DecorView/FrameLayout are technically editable, but showing ✏️ on them is noise.
    function isUsefulEdit(node) {
        const engine = editEngine(node);
        if (engine !== 'view') return Boolean(engine);
        if (node.system) return false;
        if (Object.hasOwn(node.properties || {}, 'text')) return true;
        return !(node.children || []).length &&
            width(node) > 0 && height(node) > 0 &&
            !/Ripple|ViewsHandler|DecorView/.test(node.className || '');
    }

    function rebuildVisibleTree() {
        const showFramework = byId('frameworkToggle').checked;
        state.visibleRoots = visibleNodes(state.snapshot?.roots, showFramework);
        if (byId('editableToggle').checked) state.visibleRoots = editableNodes(state.visibleRoots);
        state.visibleFlat = flatten(state.visibleRoots);
        updateCounts();
    }

    function expandAll() {
        state.expanded.clear();
        state.visibleFlat.forEach(({ node }) => state.expanded.add(node.id));
        byId('expandButton').textContent = 'Collapse all';
    }

    function updateCounts() {
        if (!state.snapshot) {
            byId('nodeCount').textContent = '';
            return;
        }
        const editable = state.visibleFlat.filter(item => isUsefulEdit(item.node)).length;
        const issues = accessibilityIssues().length;
        byId('nodeCount').textContent =
            `${state.visibleFlat.length} components · ${editable} editable · ${issues} accessibility issue${issues === 1 ? '' : 's'}`;
        byId('accessibilityTabCount').textContent = issues ? String(issues) : '';
        byId('accessibilityTabCount').classList.toggle('warning', issues > 0);
    }

    // ---------- loading ----------

    function scheduleWarmupRefresh() {
        if (!state.warmupActive || state.warmupRetries <= 0) {
            state.warmupActive = false;
            return false;
        }
        state.warmupRetries -= 1;
        if (state.warmupTimer) clearTimeout(state.warmupTimer);
        state.warmupTimer = setTimeout(refresh, 600);
        return true;
    }

    async function refresh() {
        if (state.loading) return;
        state.loading = true;
        updateHistoryButtons();
        setStatus('Reading the current screen…');
        byId('refreshButton').disabled = true;
        try {
            const response = await fetch(`/api/layoutinspector/snapshot?t=${Date.now()}`, { cache: 'no-store' });
            const data = await readJsonResponse(response);
            if (data.error) throw new Error(data.error);
            if (!Array.isArray(data.roots)) throw new Error('Invalid Layout Inspector snapshot response');
            const firstLoad = !state.snapshot;
            state.snapshot = data;
            state.flat = flatten(data.roots);
            state.issueCache = null;
            state.contrastIssues = [];
            rebuildVisibleTree();
            if (firstLoad) expandAll();
            else state.visibleFlat.forEach(({ node }) => { if (!state.expanded.has(node.id) && node.children?.length) state.expanded.add(node.id); });
            if (state.selected) {
                state.selected = state.visibleFlat.find(({ node }) =>
                    state.selected.composeEditKey
                        ? node.composeEditKey === state.selected.composeEditKey
                        : node.id === state.selected.id
                )?.node || null;
            }
            renderTree();
            renderSide();
            await refreshImage();
            setStatus(`${data.activity.split('.').pop()} · ${data.composeStatus}`, 'ready');
            if (data.composeStatus === 'Compose tooling initializing') {
                if (!state.warmupActive) {
                    state.warmupActive = true;
                    state.warmupRetries = 5;
                }
                scheduleWarmupRefresh();
            } else {
                state.warmupActive = false;
                state.warmupRetries = 0;
            }
        } catch (error) {
            if (state.warmupActive && scheduleWarmupRefresh()) {
                setStatus('Finishing Compose hierarchy capture…');
            } else {
                setStatus(error.message || 'Unable to inspect the layout', 'error');
            }
        } finally {
            state.loading = false;
            byId('refreshButton').disabled = false;
            updateHistoryButtons();
        }
    }

    async function refreshImage() {
        const response = await fetch(`/api/layoutinspector/capture?t=${Date.now()}`, { cache: 'no-store' });
        if (!response.ok) throw new Error('The hierarchy loaded, but the screen capture failed');
        const blob = await response.blob();
        if (state.imageUrl) URL.revokeObjectURL(state.imageUrl);
        state.imageUrl = URL.createObjectURL(blob);
        const image = byId('screenImage');
        await new Promise((resolve, reject) => {
            image.onload = resolve;
            image.onerror = reject;
            image.src = state.imageUrl;
        });
        byId('previewEmpty').hidden = true;
        byId('deviceFrame').hidden = state.threeD;
        computeContrastIssues();
        updateCounts();
        updateHighlight();
        renderOverlay();
        if (state.sideTab === 'accessibility') renderSide();
        if (state.threeD) build3DScene();
    }

    // ---------- component tree ----------

    function matches(node, query) {
        if (!query) return true;
        const parameters = (node.parameters || []).flatMap(parameter => [parameter.name, parameter.value]);
        const own = [
            nodeLabel(node),
            node.className,
            node.source?.file,
            ...Object.values(node.properties || {}),
            ...parameters,
            ...(node.modifiers || [])
        ]
            .join(' ')
            .toLowerCase()
            .includes(query);
        return own || (node.children || []).some(child => matches(child, query));
    }

    function ownText(node) {
        const composeText = (node.parameters || []).find(parameter => parameter.name === 'text')?.value;
        return cleanText(composeText || node.properties?.text || '');
    }

    function firstText(node) {
        const own = ownText(node);
        if (own) return own;
        for (const child of node.children || []) {
            const value = firstText(child);
            if (value) return value;
        }
        return '';
    }

    function nodeLabel(node) {
        const text = ownText(node) || (['SectionTitle', 'ToolCard'].includes(node.name) ? firstText(node) : '');
        return text ? `${node.name} · ${text}` : node.name;
    }

    function typeLabel(node) {
        switch (node.type) {
            case 'view': return 'Android View';
            case 'compose': return 'Composable';
            case 'compose-host': return 'Compose host';
            default: return node.type || '';
        }
    }

    function renderTree() {
        const query = byId('treeSearch').value.trim().toLowerCase();
        const content = state.visibleRoots
            .filter(node => matches(node, query))
            .map(node => renderNode(node, 0, query))
            .join('');
        byId('treeContent').innerHTML = content ||
            `<div class="li-tree-empty">${state.snapshot ? 'No matching components' : 'Press Refresh to read the running screen'}</div>`;

        document.querySelectorAll('.li-node-row').forEach(row => {
            row.addEventListener('click', event => {
                event.stopPropagation();
                const node = state.visibleFlat.find(item => item.node.id === row.dataset.id)?.node;
                if (node) selectNode(node);
            });
        });
        document.querySelectorAll('.li-chevron').forEach(button => {
            button.addEventListener('click', event => {
                event.stopPropagation();
                const id = button.parentElement.dataset.id;
                state.expanded.has(id) ? state.expanded.delete(id) : state.expanded.add(id);
                renderTree();
            });
        });
    }

    function renderNode(node, depth, query) {
        if (!matches(node, query)) return '';
        const children = node.children || [];
        const expanded = state.expanded.has(node.id) || Boolean(query);
        const selected = state.selected?.id === node.id ? ' selected' : '';
        const nodeWidth = width(node);
        const nodeHeight = height(node);
        const label = nodeLabel(node);
        const dimensions = nodeWidth || nodeHeight
            ? `<span class="li-node-size">${toDp(nodeWidth)}×${toDp(nodeHeight)}dp</span>`
            : '';
        const editable = isUsefulEdit(node)
            ? `<span class="li-editable-badge${hasActiveEdits(node) ? ' active' : ''}" title="${hasActiveEdits(node) ? 'Edited live' : 'Can be edited live'}">${hasActiveEdits(node) ? 'EDITED' : '✏️'}</span>`
            : '';
        const row = `
            <div class="li-node-row${selected}" data-id="${escapeHtml(node.id)}" style="padding-left:${depth * 14}px">
                <span class="li-chevron">${children.length ? (expanded ? '▾' : '▸') : ''}</span>
                <span class="li-node-type ${escapeHtml(node.type)}" title="${escapeHtml(typeLabel(node))}"></span>
                <span class="li-node-name" title="${escapeHtml(label)}">${escapeHtml(label)}</span>
                ${editable}
                ${dimensions}
            </div>`;
        if (!expanded) return row;
        return row + children.map(child => renderNode(child, depth + 1, query)).join('');
    }

    function selectNode(node) {
        state.selected = node;
        state.highlightBounds = null;
        renderTree();
        renderSide();
        updateHighlight();
        update3DSelection();
        document.querySelector('.li-node-row.selected')?.scrollIntoView({ block: 'nearest' });
    }

    function selectByBounds(bounds) {
        let best = null;
        let bestScore = 0;
        for (const { node } of state.visibleFlat) {
            const score = overlapRatio(node.bounds, bounds);
            if (score > bestScore) {
                best = node;
                bestScore = score;
            }
        }
        if (best && bestScore >= 0.5) {
            selectNode(best);
        } else {
            state.selected = null;
            state.highlightBounds = bounds;
            renderTree();
            renderSide();
            updateHighlight();
            update3DSelection();
        }
    }

    // ---------- side panel ----------

    function setSideTab(tab) {
        state.sideTab = tab;
        renderSide();
    }

    function renderSide() {
        document.querySelectorAll('.li-side-tab').forEach(button => {
            button.classList.toggle('active', button.dataset.tab === state.sideTab);
        });
        const container = byId('sideContent');
        container.innerHTML = state.sideTab === 'accessibility' ? accessibilityPanel() : propertiesPanel();
        bindSide(container);
    }

    function bindSide(container) {
        const target = state.selected;
        container.querySelector('[data-edit="apply"]')?.addEventListener('click', () => applyLiveEdits(target));
        container.querySelector('[data-edit="reset"]')?.addEventListener('click', () => resetLiveEdits(target));
        container.querySelector('[data-edit="reset-all"]')?.addEventListener('click', () => resetLiveEdits(null));

        container.querySelectorAll('[data-issue-index]').forEach(item => {
            item.addEventListener('click', () => {
                const issue = accessibilityIssues()[Number(item.dataset.issueIndex)];
                if (issue) selectByBounds(issue.bounds);
            });
        });
        container.querySelectorAll('details[data-fix-key]').forEach(details => {
            details.addEventListener('toggle', () => {
                if (details.open) {
                    state.openFixes.add(details.dataset.fixKey);
                } else {
                    state.openFixes.delete(details.dataset.fixKey);
                }
            });
        });
        container.querySelectorAll('[data-copy]').forEach(button => {
            button.addEventListener('click', event => {
                event.stopPropagation();
                copyText(button.dataset.copy, button);
            });
        });
        container.querySelectorAll('[data-apply-contrast]').forEach(button => {
            button.addEventListener('click', event => {
                event.stopPropagation();
                const issue = accessibilityIssues()[Number(button.dataset.applyContrast)];
                if (issue) applyContrastFix(issue);
            });
        });
        container.querySelector('details.li-walk')?.addEventListener('toggle', event => {
            state.walkOpen = event.currentTarget.open;
        });
        container.querySelectorAll('[data-walk-index]').forEach(item => {
            item.addEventListener('click', () => {
                const node = focusOrder()[Number(item.dataset.walkIndex)];
                if (node) selectByBounds(node.bounds);
            });
        });
    }

    function propertiesPanel() {
        const node = state.selected;
        if (!node) {
            return `<div class="li-properties-empty">Click an element in the Preview or in Components to see its details.</div>`;
        }
        const overview = {
            type: typeLabel(node),
            class: node.className,
            size: `${toDp(width(node))} × ${toDp(height(node))} dp  (${width(node)} × ${height(node)} px)`,
            position: `x ${node.bounds.left}, y ${node.bounds.top} px`
        };
        if (node.source) overview.source = `${node.source.file}:${node.source.line}`;
        return `
            <div class="li-properties">
                <div class="li-node-heading">${escapeHtml(node.name)}<br><span class="li-badge ${escapeHtml(node.type)}">${escapeHtml(typeLabel(node))}</span></div>
                ${liveEditPanel(node)}
                ${section('Overview', rows(overview))}
                ${section('Properties', rows(node.properties || {}))}
                ${section('Parameters', parameterRows(node.parameters || []))}
                ${section('Modifier chain', (node.modifiers || []).map(value => `<div class="li-modifier">${escapeHtml(value)}</div>`).join(''))}
            </div>`;
    }

    // ---------- live editing ----------

    function liveEditPanel(node) {
        const engine = editEngine(node);
        if (!engine) {
            const message = 'Nothing on this element can be changed live. Text, colours, font sizes, padding, width and height of your composables and Views are editable.';
            return `
                <div class="li-live-edit readonly">
                    <div class="li-edit-engine">🔒 Read only</div>
                    <div class="li-edit-note">${escapeHtml(message)}</div>
                </div>`;
        }
        const fields = engine === 'view' ? viewEditFields(node) : composeEditFields(node);
        return `
            <div class="li-live-edit">
                <div class="li-edit-engine">✏️ Live edit${hasActiveEdits(node) ? ' · <span class="li-edited-label">edited</span>' : ''}</div>
                <div class="li-edit-note">Changes apply to the running app right away. Your source code is not modified.</div>
                <div class="li-edit-grid">${fields.join('')}</div>
                <div class="li-edit-actions">
                    <button data-edit="apply" class="li-edit-button primary">Apply</button>
                    <button data-edit="reset" class="li-edit-button">Reset</button>
                    <button data-edit="reset-all" class="li-edit-button danger">Reset all</button>
                </div>
                <div id="liveEditFeedback" class="li-edit-feedback"></div>
            </div>`;
    }

    function editEngine(node) {
        if (!node) return null;
        if (node.id?.startsWith('v:') || node.id?.startsWith('s:v:')) return 'view';
        if (node.composeEditKey && (node.id?.startsWith('c:') || node.id?.startsWith('s:c:')) &&
            (node.parameters || []).some(parameter => parameter.editType)) return 'compose';
        return null;
    }

    function hasActiveEdits(node) {
        return (node.parameters || []).some(parameter => parameter.edited);
    }

    function viewEditFields(node) {
        const properties = node.properties || {};
        const density = state.snapshot?.density || 1;
        const fields = [
            editSelect('Visibility', 'visibility', properties.visibility || 'visible', ['visible', 'invisible', 'gone']),
            editSelect('Enabled', 'enabled', properties.enabled || 'true', ['true', 'false']),
            editInput('Alpha', 'alpha', properties.alpha || '1', 'number', '0.1', '0', '1'),
            editInput('Background', 'backgroundColor', properties.backgroundColor || '', 'text', '', '', '', '#AARRGGBB'),
            editInput('Width (dp)', 'widthDp', properties.widthDp || (width(node) / density).toFixed(1), 'number', '0.5', '1'),
            editInput('Height (dp)', 'heightDp', properties.heightDp || (height(node) / density).toFixed(1), 'number', '0.5', '1'),
            editInput('Padding L,T,R,B', 'paddingDp', properties.paddingDp || '0, 0, 0, 0'),
            editInput('Margins L,T,R,B', 'marginsDp', properties.marginsDp || '', 'text', '', '', '', 'dp, comma separated'),
            editInput('Move X (dp)', 'translationXDp', properties.translationXDp || '0', 'number', '0.5'),
            editInput('Move Y (dp)', 'translationYDp', properties.translationYDp || '0', 'number', '0.5'),
            editInput('Scale X', 'scaleX', properties.scaleX || '1', 'number', '0.05', '0.1', '5'),
            editInput('Scale Y', 'scaleY', properties.scaleY || '1', 'number', '0.05', '0.1', '5'),
            editInput('Rotation', 'rotation', properties.rotation || '0', 'number', '1', '-360', '360'),
            editInput('Elevation (dp)', 'elevationDp', properties.elevationDp || '0', 'number', '0.5'),
            editInput('Description', 'contentDescription', properties.contentDescription || '')
        ];
        if (Object.hasOwn(properties, 'text')) {
            fields.unshift(editTextarea('Text', 'text', properties.text || ''));
            fields.push(editInput('Text color', 'textColor', properties.textColor || '', 'text', '', '', '', '#AARRGGBB'));
            fields.push(editInput('Text size (sp)', 'textSizeSp', properties.textSizeSp || '16', 'number', '0.5', '1'));
        }
        return fields;
    }

    function composeEditFields(node) {
        return (node.parameters || [])
            .filter(parameter => parameter.editType)
            .map(parameter => composeParameterField(parameter));
    }

    function composeParameterField(parameter) {
        const value = composeParameterValue(parameter);
        const label = `${parameter.name} · ${parameter.editType}`;
        if (parameter.editType === 'boolean') return editSelect(label, parameter.name, value, ['true', 'false']);
        if (parameter.editType === 'enum') return editSelect(label, parameter.name, value, parameter.options || []);
        if (parameter.editType === 'string') return editTextarea(label, parameter.name, value);
        const placeholder = parameter.editType === 'color'
            ? '#AARRGGBB'
            : parameter.editType === 'textUnit'
                ? '16sp or 1.2em'
                : parameter.editType === 'dp'
                    ? 'dp'
                    : parameter.editType === 'long' ? 'integer or #AARRGGBB' : 'number';
        return editInput(label, parameter.name, value, 'text', '', '', '', placeholder);
    }

    function composeParameterValue(parameter) {
        const value = String(parameter.value ?? '');
        if (parameter.editType === 'string' && value.startsWith('"') && value.endsWith('"')) {
            try { return JSON.parse(value); } catch (_) { return value.slice(1, -1); }
        }
        if (parameter.editType === 'long' && !/^-?\d+$/.test(value) && !/^#[0-9a-f]{6,8}$/i.test(value)) return '';
        if (value === 'Unspecified') return '';
        return value;
    }

    function editInput(label, property, value, type = 'text', step = '', min = '', max = '', placeholder = '') {
        return [
            '<label class="li-edit-field">',
            `<span>${escapeHtml(label)}</span>`,
            `<input data-live-property="${escapeHtml(property)}" data-initial="${escapeHtml(value)}"`,
            ` type="${type}" value="${escapeHtml(value)}"`,
            step ? ` step="${step}"` : '',
            min ? ` min="${min}"` : '',
            max ? ` max="${max}"` : '',
            ` placeholder="${escapeHtml(placeholder)}">`,
            '</label>'
        ].join('');
    }

    function editTextarea(label, property, value) {
        return [
            '<label class="li-edit-field wide">',
            `<span>${escapeHtml(label)}</span>`,
            `<textarea data-live-property="${escapeHtml(property)}" data-initial="${escapeHtml(value)}" rows="2">`,
            escapeHtml(value),
            '</textarea></label>'
        ].join('');
    }

    function editSelect(label, property, value, options) {
        const choices = options
            .map(option => `<option value="${escapeHtml(option)}"${option === value ? ' selected' : ''}>${escapeHtml(option)}</option>`)
            .join('');
        return [
            '<label class="li-edit-field">',
            `<span>${escapeHtml(label)}</span>`,
            `<select data-live-property="${escapeHtml(property)}" data-initial="${escapeHtml(value)}">`,
            choices,
            '</select></label>'
        ].join('');
    }

    async function applyLiveEdits(node) {
        if (!node) return;
        const values = {};
        byId('sideContent').querySelectorAll('[data-live-property]').forEach(input => {
            if (input.value !== input.dataset.initial) values[input.dataset.liveProperty] = input.value;
        });
        if (!Object.keys(values).length) {
            setEditFeedback('Change at least one value before applying', true);
            return;
        }
        setEditFeedback('Applying…');
        try {
            const request = { kind: 'layout', nodeId: node.id, bounds: node.bounds, composeEditKey: node.composeEditKey, values };
            const result = await applyHistoryEntry(request);
            state.history.splice(state.historyCursor);
            state.history.push(request);
            state.historyCursor = state.history.length;
            updateHistoryButtons();
            await refresh();
            setStatus(`${result.message} · ${result.activeEdits} active edit${result.activeEdits === 1 ? '' : 's'}`, 'ready');
        } catch (error) {
            setEditFeedback(error.message || 'Unable to apply the edit', true);
        }
    }

    async function resetLiveEdits(node) {
        setEditFeedback('Resetting…');
        try {
            const result = node
                ? await postJson('/api/layoutinspector/reset', { nodeId: node.id, composeEditKey: node.composeEditKey })
                : await postJson('/api/layoutinspector/reset', {});
            state.history = node
                ? state.history.filter(entry =>
                    entry.nodeId !== node.id &&
                    (!node.composeEditKey || entry.composeEditKey !== node.composeEditKey))
                : [];
            state.historyCursor = state.history.length;
            updateHistoryButtons();
            await refresh();
            setStatus(`${result.message} · ${result.activeEdits} active edits`, 'ready');
        } catch (error) {
            setEditFeedback(error.message || 'Unable to reset the edit', true);
        }
    }

    function updateHistoryButtons() {
        byId('undoButton').disabled = state.loading || state.historyCursor === 0;
        byId('redoButton').disabled = state.loading || state.historyCursor >= state.history.length;
    }

    async function replayHistory(cursor) {
        cursor = Math.max(0, Math.min(cursor, state.history.length));
        byId('undoButton').disabled = true;
        byId('redoButton').disabled = true;
        setStatus('Replaying live edits…');
        try {
            await postJson('/api/layoutinspector/reset', {});
            for (const request of state.history.slice(0, cursor)) await applyHistoryEntry(request);
            state.historyCursor = cursor;
            await refresh();
            setStatus(`${cursor} edit${cursor === 1 ? '' : 's'} applied`, 'ready');
        } catch (error) {
            setStatus(error.message || 'Unable to replay live edits', 'error');
        } finally {
            updateHistoryButtons();
        }
    }

    function applyHistoryEntry(request) {
        return postJson('/api/layoutinspector/edit', request);
    }

    async function postJson(url, body) {
        const response = await fetch(url, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(body)
        });
        const result = await readJsonResponse(response);
        if (result.success === false) throw new Error(result.message || `Request failed (${response.status})`);
        return result;
    }

    function setEditFeedback(message, error = false) {
        const feedback = byId('liveEditFeedback');
        if (!feedback) return;
        feedback.textContent = message;
        feedback.classList.toggle('error', error);
    }

    function section(title, content) {
        if (!content) return '';
        return `<div class="li-section-title">${escapeHtml(title)}</div>${content}`;
    }

    function rows(values) {
        return Object.entries(values)
            .filter(([, value]) => value !== '' && value !== undefined && value !== null)
            .map(([key, value]) => propertyRow(key, value))
            .join('');
    }

    function parameterRows(parameters) {
        return parameters.map(parameter => propertyRow(
            parameter.edited ? `${parameter.name} · edited` : parameter.name,
            parameter.value,
            parameter.edited
        )).join('');
    }

    function propertyRow(key, value, edited = false) {
        return `<div class="li-property-row${edited ? ' edited' : ''}"><span class="li-property-key">${escapeHtml(key)}</span><span class="li-property-value">${escapeHtml(value)}</span></div>`;
    }

    // ---------- accessibility ----------

    function semanticsRoots() {
        return (byId('unmergedToggle').checked
            ? state.snapshot?.semanticsUnmergedRoots
            : state.snapshot?.semanticsMergedRoots) || [];
    }

    function issueKind(message) {
        const text = message.toLowerCase();
        if (text.includes('label')) return 'label';
        if (text.includes('touch target')) return 'touch';
        if (text.includes('test tag')) return 'tag';
        return 'other';
    }

    function a11yLabel(node) {
        const properties = node.properties || {};
        return cleanText(properties.ContentDescription) ||
            cleanText(properties.Text) ||
            cleanText(properties.EditableText) ||
            cleanText(properties.contentDescription) ||
            cleanText(properties.text);
    }

    function isClickable(node) {
        return (node.actions || []).some(action => action.startsWith('OnClick'));
    }

    function textNodes() {
        return state.flat
            .map(({ node }) => node)
            .filter(node => node.type !== 'semantics' && width(node) > 0 && height(node) > 0 && ownText(node))
            .map(node => {
                const fontSize = (node.parameters || []).find(parameter => parameter.name === 'fontSize')?.value;
                return { node, size: parseSp(fontSize) ?? parseSp(`${node.properties?.textSizeSp || ''}sp`) };
            });
    }

    function accessibilityIssues() {
        if (!state.snapshot) return [];
        if (state.issueCache) return state.issueCache;
        const issues = [];
        const roots = semanticsRoots();

        flatten(roots).forEach(({ node }) => {
            (node.issues || []).forEach(issue => issues.push({
                kind: issueKind(issue.message),
                message: issue.message,
                label: a11yLabel(node) || node.name,
                bounds: node.bounds
            }));
        });

        const walk = (nodes, insideClickable) => (nodes || []).forEach(node => {
            const clickable = isClickable(node);
            if (clickable && insideClickable) {
                issues.push({ kind: 'nested', message: 'Clickable element inside another clickable', label: a11yLabel(node) || node.name, bounds: node.bounds });
            }
            walk(node.children, insideClickable || clickable);
        });
        walk(roots, false);

        textNodes().forEach(({ node, size }) => {
            if (size !== null && size > 0 && size < 12) {
                issues.push({ kind: 'textSize', message: `Text is ${size}sp (smaller than 12sp)`, label: ownText(node), bounds: node.bounds, nodeId: node.id });
            }
        });

        issues.push(...state.contrastIssues);

        const seen = new Set();
        state.issueCache = issues.filter(issue => {
            const b = issue.bounds;
            const key = `${issue.kind}|${issue.message}|${b.left},${b.top},${b.right},${b.bottom}`;
            if (seen.has(key)) return false;
            seen.add(key);
            return true;
        });
        return state.issueCache;
    }

    function focusOrder() {
        return flatten(state.snapshot?.semanticsMergedRoots || [])
            .map(({ node }) => node)
            .filter(node => width(node) > 0 && height(node) > 0 && (a11yLabel(node) || isClickable(node)));
    }

    function contains(outer, inner, tolerance = 2) {
        return inner.left >= outer.left - tolerance && inner.top >= outer.top - tolerance &&
            inner.right <= outer.right + tolerance && inner.bottom <= outer.bottom + tolerance;
    }

    // Returns the semantics node TalkBack focuses for this element. Elements merged into a parent
    // (e.g. Text inside Button) are read as part of that parent.
    function matchSemantics(node) {
        const candidates = flatten(semanticsRoots()).map(item => item.node);
        let best = null;
        let bestScore = 0;
        for (const candidate of candidates) {
            const score = overlapRatio(candidate.bounds, node.bounds);
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        if (best && bestScore >= 0.6) return { node: best, partOf: false };
        const parent = candidates
            .filter(candidate => contains(candidate.bounds, node.bounds) && (a11yLabel(candidate) || isClickable(candidate)))
            .sort((a, b) => area(a.bounds) - area(b.bounds))[0];
        if (parent) return { node: parent, partOf: true };
        return null;
    }

    function viewRole(node) {
        const className = node.className || '';
        if (/CheckBox/.test(className)) return 'Checkbox';
        if (/Switch/.test(className)) return 'Switch';
        if (/RadioButton/.test(className)) return 'Radio button';
        if (/EditText/.test(className)) return 'Edit box';
        if (/Button/.test(className)) return 'Button';
        if (/ImageView/.test(className) && isClickable(node)) return 'Button';
        return '';
    }

    function announcement(node) {
        const properties = node.properties || {};
        const parts = [];
        const label = a11yLabel(node);
        if (label) parts.push(label);
        const role = cleanText(properties.Role) || viewRole(node);
        if (role) parts.push(role);
        if (Object.hasOwn(properties, 'Heading')) parts.push('Heading');
        const description = cleanText(properties.StateDescription);
        if (description) parts.push(description);
        if (properties.ToggleableState) {
            parts.push(/\bOn\b/.test(properties.ToggleableState) ? 'checked'
                : /\bOff\b/.test(properties.ToggleableState) ? 'not checked' : 'partially checked');
        }
        if (properties.checked) parts.push(properties.checked === 'true' ? 'checked' : 'not checked');
        if (properties.Selected === 'true' || properties.selected === 'true') parts.push('selected');
        const disabled = properties.enabled === 'false';
        if (disabled) parts.push('disabled');
        const hints = [];
        if (!disabled && isClickable(node)) hints.push('Double-tap to activate');
        if (!disabled && (node.actions || []).some(action => action.startsWith('OnLongClick'))) hints.push('double-tap and hold to long press');
        return { text: parts.join(', '), hint: hints.join(', '), labelled: Boolean(label) };
    }

    function issueKey(issue) {
        const b = issue.bounds;
        return `${issue.kind}|${b.left},${b.top},${b.right},${b.bottom}`;
    }

    // The layout node (with source location when available) responsible for an issue.
    function issueTarget(issue) {
        if (issue.nodeId) {
            const direct = state.flat.find(item => item.node.id === issue.nodeId)?.node;
            if (direct) return direct;
        }
        let best = null;
        let bestScore = 0;
        for (const { node } of state.flat) {
            if (node.type === 'semantics') continue;
            const score = overlapRatio(node.bounds, issue.bounds) + (node.source ? 0.05 : 0);
            if (score > bestScore) {
                best = node;
                bestScore = score;
            }
        }
        return bestScore >= 0.5 ? best : null;
    }

    function fixSnippet(issue, compose) {
        switch (issue.kind) {
            case 'label':
                return compose
                    ? 'Modifier.semantics {\n    contentDescription = "Describe what this does"\n}\n// For Icon / Image: pass contentDescription = "…" instead of null'
                    : 'android:contentDescription="@string/describe_what_this_does"';
            case 'touch':
                return compose
                    ? 'Modifier.minimumInteractiveComponentSize()\n// or Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)'
                    : 'android:minWidth="48dp"\nandroid:minHeight="48dp"\n// or enlarge the hit area with a TouchDelegate';
            case 'contrast':
                return issue.suggestion
                    ? (compose ? `color = Color(0xFF${issue.suggestion})` : `android:textColor="#${issue.suggestion}"`)
                    : (compose ? 'color = MaterialTheme.colorScheme.onSurface' : 'android:textColor="?attr/colorOnSurface"');
            case 'textSize':
                return compose ? 'fontSize = 12.sp // or larger, e.g. MaterialTheme.typography.bodySmall' : 'android:textSize="12sp"';
            case 'nested':
                return compose
                    ? '// Keep only one clickable, or merge the inner content into the outer one:\nModifier.semantics(mergeDescendants = true) { }'
                    : '// Keep only one clickable view, or hide the inner one from TalkBack:\nandroid:importantForAccessibility="no"';
            case 'tag':
                return compose ? 'Modifier.testTag("unique_tag_name")' : 'android:id="@+id/unique_id"';
            default:
                return '';
        }
    }

    function contrastFixable(issue) {
        const node = issueTarget(issue);
        if (!node || !issue.suggestion) return false;
        if (editEngine(node) === 'compose') {
            return (node.parameters || []).some(parameter => parameter.name === 'color' && parameter.editType === 'color');
        }
        return editEngine(node) === 'view' && Object.hasOwn(node.properties || {}, 'text');
    }

    function issueItem(issue, index) {
        const kind = ISSUE_KINDS[issue.kind] || ISSUE_KINDS.other;
        const target = issueTarget(issue);
        const compose = target ? target.type !== 'view' : !String(issue.nodeId || '').startsWith('v:');
        const snippet = fixSnippet(issue, compose);
        const key = issueKey(issue);
        const source = target?.source;
        const swatches = issue.kind === 'contrast' && issue.fg
            ? `<div class="li-contrast-row">
                    <span class="li-swatch" style="background:#${issue.fg}" title="Text #${issue.fg}"></span>
                    <span class="li-contrast-on">on</span>
                    <span class="li-swatch" style="background:#${issue.bg}" title="Background #${issue.bg}"></span>
                    ${issue.suggestion ? `<span class="li-contrast-arrow">→</span>
                    <span class="li-swatch" style="background:#${issue.suggestion}" title="Suggested #${issue.suggestion}"></span>
                    <code>#${issue.suggestion}</code>
                    ${contrastFixable(issue) ? `<button class="li-mini-button primary" data-apply-contrast="${index}">Apply live</button>` : ''}` : ''}
               </div>`
            : '';
        const fix = snippet || source
            ? `<details class="li-fix" data-fix-key="${escapeHtml(key)}"${state.openFixes.has(key) ? ' open' : ''}>
                    <summary>How to fix</summary>
                    ${source ? `<div class="li-fix-location">📄 ${escapeHtml(source.file)}:${source.line}</div>` : ''}
                    ${snippet ? `<pre class="li-fix-code">${escapeHtml(snippet)}</pre>
                    <button class="li-mini-button" data-copy="${escapeHtml(snippet)}">Copy code</button>` : ''}
               </details>`
            : '';
        return `
            <div class="li-a11y-issue ${issue.kind}">
                <span class="li-a11y-icon">${kind.icon}</span>
                <div class="li-a11y-body">
                    <div class="li-a11y-main"${index === undefined ? '' : ` data-issue-index="${index}"`}>
                        <strong>${escapeHtml(issue.message)}</strong>
                        ${issue.label ? `<span class="li-a11y-element">${escapeHtml(issue.label)}</span>` : ''}
                        ${kind.tip ? `<em>${escapeHtml(kind.tip)}</em>` : ''}
                    </div>
                    ${swatches}
                    ${fix}
                </div>
            </div>`;
    }

    function selectedAccessibility(node) {
        const issues = accessibilityIssues();
        const ownIssues = issues
            .map((issue, index) => ({ issue, index }))
            .filter(({ issue }) => overlapRatio(issue.bounds, node.bounds) >= 0.6);
        const match = matchSemantics(node);
        const issuesHtml = ownIssues.map(({ issue, index }) => issueItem(issue, index)).join('');
        if (!match) {
            return `
                <div class="li-a11y-card">
                    <div class="li-a11y-card-title">Selected · ${escapeHtml(node.name)}</div>
                    <div class="li-a11y-muted">TalkBack skips this element. That is normal for layout containers and decorative content.</div>
                    ${issuesHtml}
                </div>`;
        }
        const semantics = match.node;
        const spoken = announcement(semantics);
        const actions = (semantics.actions || []).map(action => `<span class="li-a11y-tag">${escapeHtml(action.split('  ')[0])}</span>`).join('');
        return `
            <div class="li-a11y-card">
                <div class="li-a11y-card-title">🔊 TalkBack says</div>
                <div class="li-a11y-speech">“${escapeHtml(spoken.text || 'Unlabelled')}”${spoken.hint ? `<span>${escapeHtml(spoken.hint)}</span>` : ''}</div>
                ${match.partOf ? `<div class="li-a11y-note">Read as part of its parent <b>${escapeHtml(a11yLabel(semantics) || semantics.name)}</b>. It does not get its own TalkBack focus.</div>` : ''}
                ${spoken.labelled || !isClickable(semantics) ? '' : '<div class="li-a11y-warn">No label: screen-reader users will not know what this does.</div>'}
                ${actions ? `<div class="li-a11y-tags">${actions}</div>` : ''}
                ${issuesHtml}
                <details class="li-a11y-details">
                    <summary>All semantics properties</summary>
                    ${rows(semantics.properties || {})}
                </details>
            </div>`;
    }

    // Linear transcript of everything TalkBack reads, in order.
    function walkthroughPanel() {
        const stops = focusOrder();
        if (!stops.length) return '';
        let previous = '';
        const items = stops.map((node, index) => {
            const spoken = announcement(node);
            const text = spoken.text || 'Unlabelled';
            const repeated = text === previous;
            previous = text;
            const flags = [
                !spoken.labelled ? '<span class="li-walk-flag">no label</span>' : '',
                repeated ? '<span class="li-walk-flag">repeated</span>' : ''
            ].join('');
            return `
                <div class="li-walk-item${spoken.labelled ? '' : ' unlabelled'}" data-walk-index="${index}">
                    <span class="li-walk-number">${index + 1}</span>
                    <div><span class="li-walk-text">“${escapeHtml(text)}”</span>${spoken.hint ? `<span class="li-walk-hint">${escapeHtml(spoken.hint)}</span>` : ''}${flags}</div>
                </div>`;
        }).join('');
        const hasHeading = stops.some(node => Object.hasOwn(node.properties || {}, 'Heading'));
        return `
            <details class="li-walk" ${state.walkOpen ? 'open' : ''}>
                <summary>🔊 What TalkBack reads on this screen <span class="li-walk-count">${stops.length} stops</span></summary>
                ${hasHeading ? '' : '<div class="li-a11y-note">No headings on this screen. TalkBack users cannot jump between sections; mark section titles with Modifier.semantics { heading() }.</div>'}
                <div class="li-walk-list">${items}</div>
            </details>`;
    }

    function accessibilityPanel() {
        if (!state.snapshot) return `<div class="li-properties-empty">Press Refresh to check the running screen.</div>`;
        const issues = accessibilityIssues();
        const counts = {};
        issues.forEach(issue => { counts[issue.kind] = (counts[issue.kind] || 0) + 1; });
        const summary = Object.entries(counts).map(([kind, count]) => {
            const info = ISSUE_KINDS[kind] || ISSUE_KINDS.other;
            return `<span class="li-a11y-chip ${kind}">${info.icon} ${count} ${escapeHtml(info.title)}${count === 1 ? '' : 's'}</span>`;
        }).join('');
        return `
            <div class="li-properties">
                ${state.selected ? selectedAccessibility(state.selected) : '<div class="li-a11y-hint">Select an element to hear what TalkBack announces for it.</div>'}
                ${walkthroughPanel()}
                <div class="li-section-title">Issues on this screen</div>
                ${issues.length
                    ? `<div class="li-a11y-summary">${summary}</div><div class="li-a11y-list">${issues.map(issueItem).join('')}</div>`
                    : '<div class="li-a11y-ok">✓ No accessibility issues found on this screen</div>'}
                <div class="li-a11y-footnote">Tip: turn on ♿ Issues in the Preview to see every problem on the screen, and try the vision simulator to check colour-only meaning. Contrast is estimated from the screenshot.</div>
            </div>`;
    }

    // ---------- fix actions: copy, apply, source context ----------

    async function copyText(text, button) {
        try {
            await navigator.clipboard.writeText(text);
        } catch (_) {
            const area = document.createElement('textarea');
            area.value = text;
            area.style.position = 'fixed';
            area.style.opacity = '0';
            document.body.appendChild(area);
            area.select();
            document.execCommand('copy');
            area.remove();
        }
        if (button) {
            const original = button.textContent;
            button.textContent = 'Copied ✓';
            setTimeout(() => { button.textContent = original; }, 1200);
        }
    }

    async function applyContrastFix(issue) {
        const node = issueTarget(issue);
        if (!node || !issue.suggestion) return;
        const color = `#FF${issue.suggestion}`;
        const values = editEngine(node) === 'compose' ? { color } : { textColor: color };
        const request = { kind: 'layout', nodeId: node.id, bounds: node.bounds, composeEditKey: node.composeEditKey, values };
        setStatus('Applying contrast fix…');
        try {
            const result = await applyHistoryEntry(request);
            state.history.splice(state.historyCursor);
            state.history.push(request);
            state.historyCursor = state.history.length;
            updateHistoryButtons();
            await refresh();
            setStatus(`Text colour changed to ${color} · ${result.activeEdits} active edit${result.activeEdits === 1 ? '' : 's'}`, 'ready');
        } catch (error) {
            setStatus(error.message || 'Unable to apply the colour', 'error');
        }
    }

    // contrast is estimated from screenshot pixels inside each text element
    function luminance(rgb) {
        const channel = value => {
            const c = value / 255;
            return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
        };
        return 0.2126 * channel(rgb[0]) + 0.7152 * channel(rgb[1]) + 0.0722 * channel(rgb[2]);
    }

    function contrastRatio(a, b) {
        const la = luminance(a);
        const lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    function estimateContrast(data, pixels) {
        const step = Math.max(1, Math.floor(pixels / 20000));
        const buckets = new Map();
        let total = 0;
        for (let i = 0; i < pixels; i += step) {
            const offset = i * 4;
            if (data[offset + 3] < 128) continue;
            const key = ((data[offset] >> 4) << 8) | ((data[offset + 1] >> 4) << 4) | (data[offset + 2] >> 4);
            const bucket = buckets.get(key) || { n: 0, r: 0, g: 0, b: 0 };
            bucket.n += 1;
            bucket.r += data[offset];
            bucket.g += data[offset + 1];
            bucket.b += data[offset + 2];
            buckets.set(key, bucket);
            total += 1;
        }
        if (total < 16) return null;
        const average = bucket => [bucket.r / bucket.n, bucket.g / bucket.n, bucket.b / bucket.n];
        const sorted = [...buckets.values()].sort((a, b) => b.n - a.n);
        const background = average(sorted[0]);
        const minimum = Math.max(3, total * 0.01);
        let best = null;
        for (const bucket of sorted.slice(1)) {
            if (bucket.n < minimum) break;
            const color = average(bucket);
            const ratio = contrastRatio(background, color);
            if (best === null || ratio > best.ratio) best = { ratio, fg: color, bg: background };
        }
        return best;
    }

    function toHex(rgb) {
        return rgb.map(value => Math.round(clamp(value, 0, 255)).toString(16).padStart(2, '0')).join('').toUpperCase();
    }

    // Closest colour (mixing towards white or black) that reaches the required contrast.
    function suggestTextColor(fg, bg, needed) {
        const mix = (target, t) => fg.map((value, index) => value + (target[index] - value) * t);
        let best = null;
        for (const target of [[255, 255, 255], [0, 0, 0]]) {
            for (let step = 1; step <= 20; step += 1) {
                const t = step / 20;
                const candidate = mix(target, t);
                if (contrastRatio(candidate, bg) >= needed) {
                    if (!best || t < best.t) best = { t, color: candidate };
                    break;
                }
            }
        }
        return best ? toHex(best.color) : null;
    }

    function computeContrastIssues() {
        state.contrastIssues = [];
        state.issueCache = null;
        const image = byId('screenImage');
        if (!state.snapshot || !image.naturalWidth) return;
        const canvas = document.createElement('canvas');
        canvas.width = image.naturalWidth;
        canvas.height = image.naturalHeight;
        const context = canvas.getContext('2d', { willReadFrequently: true });
        context.drawImage(image, 0, 0);
        const scaleX = image.naturalWidth / state.snapshot.width;
        const scaleY = image.naturalHeight / state.snapshot.height;
        const seen = new Set();
        for (const { node, size } of textNodes().slice(0, 400)) {
            const bounds = node.bounds;
            const key = `${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}`;
            if (seen.has(key)) continue;
            seen.add(key);
            const x = clamp(Math.floor(bounds.left * scaleX), 0, canvas.width);
            const y = clamp(Math.floor(bounds.top * scaleY), 0, canvas.height);
            const w = Math.min(canvas.width - x, Math.ceil(width(node) * scaleX));
            const h = Math.min(canvas.height - y, Math.ceil(height(node) * scaleY));
            if (w < 4 || h < 4) continue;
            let data;
            try {
                data = context.getImageData(x, y, w, h).data;
            } catch (_) {
                return;
            }
            const estimate = estimateContrast(data, w * h);
            if (estimate === null || estimate.ratio < 1.25) continue;
            const needed = size !== null && size >= 18 ? 3 : 4.5;
            if (estimate.ratio < needed) {
                state.contrastIssues.push({
                    kind: 'contrast',
                    message: `Low text contrast ${estimate.ratio.toFixed(1)}:1 (needs ${needed}:1)`,
                    label: ownText(node),
                    bounds,
                    nodeId: node.id,
                    fg: toHex(estimate.fg),
                    bg: toHex(estimate.bg),
                    suggestion: suggestTextColor(estimate.fg, estimate.bg, needed)
                });
            }
        }
        state.issueCache = null;
    }

    // ---------- preview ----------

    function updateHighlight() {
        const highlight = byId('nodeHighlight');
        const image = byId('screenImage');
        const bounds = state.selected?.bounds || state.highlightBounds;
        if (!bounds || !state.snapshot || !image.clientWidth || !area(bounds)) {
            highlight.style.display = 'none';
            return;
        }
        const scaleX = image.clientWidth / state.snapshot.width;
        const scaleY = image.clientHeight / state.snapshot.height;
        highlight.style.left = `${bounds.left * scaleX}px`;
        highlight.style.top = `${bounds.top * scaleY}px`;
        highlight.style.width = `${(bounds.right - bounds.left) * scaleX}px`;
        highlight.style.height = `${(bounds.bottom - bounds.top) * scaleY}px`;
        highlight.style.display = 'block';
    }

    function renderOverlay() {
        const overlay = byId('a11yOverlay');
        const image = byId('screenImage');
        const showIssues = byId('a11yOverlayToggle').checked;
        const showOrder = byId('focusOrderToggle').checked;
        if (!state.snapshot || !image.clientWidth || (!showIssues && !showOrder)) {
            overlay.innerHTML = '';
            return;
        }
        const scaleX = image.clientWidth / state.snapshot.width;
        const scaleY = image.clientHeight / state.snapshot.height;
        const box = (bounds, classes, inner = '') =>
            `<div class="${classes}" style="left:${bounds.left * scaleX}px;top:${bounds.top * scaleY}px;width:${(bounds.right - bounds.left) * scaleX}px;height:${(bounds.bottom - bounds.top) * scaleY}px">${inner}</div>`;
        let html = '';
        if (showIssues) {
            html += accessibilityIssues()
                .map(issue => box(issue.bounds, `li-a11y-box ${issue.kind}`, `<span>${(ISSUE_KINDS[issue.kind] || ISSUE_KINDS.other).icon}</span>`))
                .join('');
        }
        if (showOrder) {
            html += focusOrder().map((node, index) => box(node.bounds, 'li-focus-box', `<span>${index + 1}</span>`)).join('');
        }
        overlay.innerHTML = html;
    }

    function selectFromPreview(event) {
        if (!state.snapshot) return;
        const rect = event.currentTarget.getBoundingClientRect();
        const x = (event.clientX - rect.left) * state.snapshot.width / rect.width;
        const y = (event.clientY - rect.top) * state.snapshot.height / rect.height;
        const candidates = state.visibleFlat
            .filter(({ node }) => x >= node.bounds.left && x <= node.bounds.right && y >= node.bounds.top && y <= node.bounds.bottom)
            .sort((a, b) => {
                const areaA = width(a.node) * height(a.node);
                const areaB = width(b.node) * height(b.node);
                if (areaA !== areaB) return areaA - areaB;
                return b.depth - a.depth;
            });
        if (candidates.length) selectNode(candidates[0].node);
    }

    // ---------- 3D (layers are slices of the real screenshot, like Android Studio) ----------

    function intersects(a, b) {
        return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
    }

    // Like Android Studio: each element sits directly above the highest element drawn before it
    // that it overlaps, so the stack reflects real drawing order without wasting depth.
    function layerLevels(items) {
        const placed = [];
        return items.map(({ node }) => {
            let level = 0;
            for (const other of placed) {
                if (other.level + 1 > level && intersects(other.bounds, node.bounds)) level = other.level + 1;
            }
            placed.push({ bounds: node.bounds, level });
            return level;
        });
    }

    // A layer shows only the element's own pixels: the regions drawn by its children are cut out,
    // because the children are rendered on their own layers above it.
    function ownPixelsCanvas(node, image, scale) {
        const w = width(node) * scale;
        const h = height(node) * scale;
        const children = (node.children || []).filter(child => width(child) > 0 && height(child) > 0);
        if (children.some(child => contains(node.bounds, child.bounds, 0))) return null;
        const ratio = Math.min(window.devicePixelRatio || 1, 2);
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.round(w * ratio));
        canvas.height = Math.max(1, Math.round(h * ratio));
        const context = canvas.getContext('2d');
        const sourceScaleX = image.naturalWidth / state.snapshot.width;
        const sourceScaleY = image.naturalHeight / state.snapshot.height;
        context.drawImage(
            image,
            node.bounds.left * sourceScaleX, node.bounds.top * sourceScaleY,
            width(node) * sourceScaleX, height(node) * sourceScaleY,
            0, 0, canvas.width, canvas.height
        );
        const k = canvas.width / width(node);
        const kY = canvas.height / height(node);
        children.forEach(child => {
            context.clearRect(
                (child.bounds.left - node.bounds.left) * k,
                (child.bounds.top - node.bounds.top) * kY,
                width(child) * k,
                height(child) * kY
            );
        });
        return canvas;
    }

    function build3DScene() {
        const stage = byId('threeDStage');
        if (!stage || stage.hidden) return;
        const image = byId('screenImage');
        if (!state.snapshot || !state.visibleFlat.length || !state.imageUrl || !image.naturalWidth) {
            stage.innerHTML = '<div class="li-3d-empty">Refresh to capture the foreground Activity</div>';
            return;
        }
        const stageRect = stage.getBoundingClientRect();
        const scale = Math.max(0.05, Math.min(
            (stageRect.width - 160) / state.snapshot.width,
            (stageRect.height - 160) / state.snapshot.height,
            1
        ));
        const sceneWidth = state.snapshot.width * scale;
        const sceneHeight = state.snapshot.height * scale;
        const items = state.visibleFlat
            .filter(({ node }) => width(node) > 0 && height(node) > 0)
            .slice(0, MAX_3D_LAYERS);
        const levels = layerLevels(items);
        state.maxLayerLevel = Math.max(0, ...levels);

        const scene = document.createElement('div');
        scene.className = 'li-3d-scene';
        scene.id = 'threeDScene';
        scene.style.width = `${sceneWidth}px`;
        scene.style.height = `${sceneHeight}px`;

        items.forEach(({ node }, index) => {
            const layer = document.createElement('div');
            layer.className = [
                'li-3d-layer',
                state.selected?.id === node.id ? 'selected' : ''
            ].filter(Boolean).join(' ');
            layer.dataset.id = node.id;
            layer.dataset.level = String(levels[index]);
            layer.title = nodeLabel(node);
            layer.style.left = `${node.bounds.left * scale}px`;
            layer.style.top = `${node.bounds.top * scale}px`;
            layer.style.width = `${width(node) * scale}px`;
            layer.style.height = `${height(node) * scale}px`;
            const pixels = ownPixelsCanvas(node, image, scale);
            if (pixels) layer.appendChild(pixels);
            layer.addEventListener('click', event => {
                event.stopPropagation();
                if (state.dragMoved) return;
                const target = state.visibleFlat.find(item => item.node.id === node.id)?.node;
                if (target) selectNode(target);
            });
            scene.appendChild(layer);
        });

        stage.innerHTML = '';
        stage.appendChild(scene);
        applyLayerDepths();
        applySceneTransform();
    }

    function applyLayerDepths() {
        const middle = (state.maxLayerLevel || 0) / 2;
        document.querySelectorAll('#threeDScene .li-3d-layer').forEach(layer => {
            layer.style.transform = `translateZ(${(Number(layer.dataset.level) - middle) * state.layerSpacing}px)`;
        });
    }

    function applySceneTransform() {
        const scene = byId('threeDScene');
        if (!scene) return;
        scene.style.transform = `scale(${state.zoom}) rotateX(${state.rotationX}deg) rotateY(${state.rotationY}deg)`;
    }

    function update3DSelection() {
        document.querySelectorAll('#threeDScene .li-3d-layer').forEach(layer => {
            layer.classList.toggle('selected', layer.dataset.id === state.selected?.id);
        });
    }

    function bind3DInteractions() {
        const stage = byId('threeDStage');
        stage.addEventListener('pointerdown', event => {
            state.pointerDown = true;
            state.dragMoved = false;
            state.dragLastX = event.clientX;
            state.dragLastY = event.clientY;
        });
        stage.addEventListener('pointermove', event => {
            if (!state.pointerDown) return;
            const dx = event.clientX - state.dragLastX;
            const dy = event.clientY - state.dragLastY;
            if (!state.dragMoved && Math.abs(dx) + Math.abs(dy) < 4) return;
            if (!state.dragMoved) {
                state.dragMoved = true;
                stage.classList.add('dragging');
                stage.setPointerCapture(event.pointerId);
            }
            state.dragLastX = event.clientX;
            state.dragLastY = event.clientY;
            state.rotationY = clamp(state.rotationY + dx * 0.4, -85, 85);
            state.rotationX = clamp(state.rotationX - dy * 0.4, -80, 80);
            applySceneTransform();
        });
        const endDrag = () => {
            state.pointerDown = false;
            stage.classList.remove('dragging');
            setTimeout(() => { state.dragMoved = false; }, 0);
        };
        stage.addEventListener('pointerup', endDrag);
        stage.addEventListener('pointercancel', endDrag);
        stage.addEventListener('wheel', event => {
            event.preventDefault();
            state.zoom = clamp(state.zoom - event.deltaY * 0.001, 0.3, 3);
            applySceneTransform();
        }, { passive: false });
    }

    function setThreeDMode(enabled) {
        state.threeD = enabled;
        byId('threeDStage').hidden = !enabled;
        byId('threeDControls').hidden = !enabled;
        byId('a11yOverlayOption').hidden = enabled;
        byId('focusOrderOption').hidden = enabled;
        byId('deviceFrame').hidden = enabled || !state.imageUrl;
        byId('previewHint').textContent = enabled
            ? 'Drag to rotate · scroll to zoom · click a layer to select it.'
            : 'Click an element to select it.';
        if (enabled) build3DScene();
        else updateHighlight();
    }

    // ---------- vision simulator (colour blindness / low vision) ----------

    const VISION_MATRICES = {
        protanopia: '0.567 0.433 0 0 0  0.558 0.442 0 0 0  0 0.242 0.758 0 0  0 0 0 1 0',
        deuteranopia: '0.625 0.375 0 0 0  0.7 0.3 0 0 0  0 0.3 0.7 0 0  0 0 0 1 0',
        tritanopia: '0.95 0.05 0 0 0  0 0.433 0.567 0 0  0 0.475 0.525 0 0  0 0 0 1 0'
    };

    function installVisionFilters() {
        const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
        svg.setAttribute('width', '0');
        svg.setAttribute('height', '0');
        svg.setAttribute('aria-hidden', 'true');
        svg.style.position = 'absolute';
        svg.innerHTML = Object.entries(VISION_MATRICES)
            .map(([name, matrix]) => `<filter id="li-vision-${name}" color-interpolation-filters="linearRGB"><feColorMatrix type="matrix" values="${matrix}"/></filter>`)
            .join('');
        document.body.appendChild(svg);
    }

    function applyVision() {
        const filter = state.vision === 'none' ? ''
            : state.vision === 'achromatopsia' ? 'grayscale(1)'
                : state.vision === 'lowvision' ? 'blur(1.6px) contrast(.85)'
                    : `url(#li-vision-${state.vision})`;
        byId('screenImage').style.filter = filter;
        byId('threeDStage').style.filter = filter;
    }

    // ---------- guide + wiring ----------

    function openHowItWorks() {
        byId('howItWorksDialog').hidden = false;
        document.body.classList.add('li-guide-open');
        byId('closeHowItWorksButton').focus();
    }

    function closeHowItWorks() {
        byId('howItWorksDialog').hidden = true;
        document.body.classList.remove('li-guide-open');
        byId('howItWorksButton').focus();
    }

    function onTreeFilterChanged() {
        rebuildVisibleTree();
        expandAll();
        if (state.selected && !state.visibleFlat.some(({ node }) => node.id === state.selected.id)) selectNode(null);
        else renderTree();
        if (state.threeD) build3DScene();
    }

    byId('howItWorksButton').addEventListener('click', openHowItWorks);
    byId('closeHowItWorksButton').addEventListener('click', closeHowItWorks);
    byId('howItWorksDialog').addEventListener('click', event => {
        if (event.target === event.currentTarget) closeHowItWorks();
    });
    document.addEventListener('keydown', event => {
        if (event.key !== 'Escape') return;
        if (!byId('howItWorksDialog').hidden) closeHowItWorks();
        byId('viewOptionsMenu').hidden = true;
    });

    byId('viewOptionsButton').addEventListener('click', event => {
        event.stopPropagation();
        byId('viewOptionsMenu').hidden = !byId('viewOptionsMenu').hidden;
    });
    byId('viewOptionsMenu').addEventListener('click', event => event.stopPropagation());
    document.addEventListener('click', () => { byId('viewOptionsMenu').hidden = true; });

    byId('refreshButton').addEventListener('click', refresh);
    byId('resetAllButton').addEventListener('click', () => resetLiveEdits(null));
    byId('undoButton').addEventListener('click', () => replayHistory(state.historyCursor - 1));
    byId('redoButton').addEventListener('click', () => replayHistory(state.historyCursor + 1));
    byId('treeSearch').addEventListener('input', renderTree);
    byId('frameworkToggle').addEventListener('change', onTreeFilterChanged);
    byId('editableToggle').addEventListener('change', onTreeFilterChanged);
    byId('unmergedToggle').addEventListener('change', () => {
        state.issueCache = null;
        updateCounts();
        renderOverlay();
        renderSide();
    });
    byId('expandButton').addEventListener('click', () => {
        const allExpanded = state.visibleFlat.every(({ node }) => !node.children?.length || state.expanded.has(node.id));
        state.expanded.clear();
        if (!allExpanded) state.visibleFlat.forEach(({ node }) => state.expanded.add(node.id));
        byId('expandButton').textContent = allExpanded ? 'Expand all' : 'Collapse all';
        renderTree();
    });
    document.querySelectorAll('.li-side-tab').forEach(button => {
        button.addEventListener('click', () => setSideTab(button.dataset.tab));
    });
    byId('screenImage').addEventListener('click', selectFromPreview);
    byId('a11yOverlayToggle').addEventListener('change', renderOverlay);
    byId('focusOrderToggle').addEventListener('change', renderOverlay);
    byId('liveToggle').addEventListener('change', event => {
        if (state.timer) clearInterval(state.timer);
        state.timer = event.target.checked ? setInterval(refresh, 2000) : null;
    });
    byId('threeDToggle').addEventListener('change', event => setThreeDMode(event.target.checked));
    byId('visionSelect').addEventListener('change', event => {
        state.vision = event.target.value;
        applyVision();
    });
    installVisionFilters();
    byId('layerSpacing').addEventListener('input', event => {
        state.layerSpacing = Number(event.target.value);
        applyLayerDepths();
    });
    byId('reset3DButton').addEventListener('click', () => {
        state.rotationX = DEFAULT_ROTATION_X;
        state.rotationY = DEFAULT_ROTATION_Y;
        state.zoom = 1;
        applySceneTransform();
    });
    bind3DInteractions();
    window.addEventListener('resize', () => {
        updateHighlight();
        renderOverlay();
        if (state.threeD) build3DScene();
    });

    renderTree();
    renderSide();
    refresh();
})();
