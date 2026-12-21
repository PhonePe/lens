// App Info Page JavaScript
(function() {
    'use strict';

    let fullData = null;

    async function getJson(url) {
        const response = await fetch(url);
        const data = await response.json();
        if (!response.ok || data.error) throw new Error(data.error || 'HTTP ' + response.status);
        return data;
    }

    function showError(error) {
        console.error('App Info:', error);
        const el = document.getElementById('appInfoError');
        el.textContent = error.message;
        el.hidden = false;
    }

    // Tab switching
    document.querySelectorAll('.ai-tab').forEach(tab => {
        tab.addEventListener('click', () => {
            document.querySelectorAll('.ai-tab').forEach(t => t.classList.remove('active'));
            document.querySelectorAll('.ai-tab-content').forEach(c => c.classList.remove('active'));
            tab.classList.add('active');
            const target = document.getElementById('tab-' + tab.dataset.tab);
            if (target) target.classList.add('active');
        });
    });

    // Refresh memory button
    const refreshBtn = document.getElementById('refreshMemory');
    if (refreshBtn) {
        refreshBtn.addEventListener('click', () => {
            document.getElementById('appInfoError').hidden = true;
            getJson('/api/appinfo/memory')
                .then(data => renderMemory(data))
                .catch(showError);
        });
    }

    // Permission search
    const permSearch = document.getElementById('permSearch');
    if (permSearch) {
        permSearch.addEventListener('input', () => {
            if (fullData && fullData.permissions) filterPermissions(permSearch.value);
        });
    }

    // Library search and category filter
    const libSearch = document.getElementById('libSearch');
    const libCategoryFilter = document.getElementById('libCategoryFilter');
    if (libSearch) {
        libSearch.addEventListener('input', () => filterLibraries());
    }
    if (libCategoryFilter) {
        libCategoryFilter.addEventListener('change', () => filterLibraries());
    }

    // Load all data
    getJson('/api/appinfo/full')
        .then(data => {
            fullData = data;
            renderSummary(data);
            renderApp(data.app);
            renderDevice(data.device);
            renderMemory(data.memory);
            renderPermissions(data.permissions);
            renderComponents(data.components);
            renderLibraries(data.libraries);
        })
        .catch(e => {
            showError(e);
            document.getElementById('appInfoContent').textContent = 'Error loading data: ' + e.message;
        });

    function renderSummary(data) {
        const app = data.app || {};
        const libs = data.libraries || {};
        setText('statAppName', app.appName || '—');
        setText('statVersion', app.versionName || '—');
        setText('statApkSize', app.apkSize || '—');
        setText('statLibCount', (libs.count || 0) + '');
    }

    function renderApp(app) {
        if (!app) return;
        const el = document.getElementById('appInfoContent');
        const rows = [
            ['Package Name', app.packageName],
            ['App Name', app.appName],
            ['Version', app.versionName + ' (' + app.versionCode + ')'],
            ['Target SDK', app.targetSdk],
            ['Min SDK', app.minSdk],
            ['Compile SDK', app.compileSdk],
            ['Debuggable', app.isDebuggable ? '✅ Yes' : '❌ No'],
            ['Process', app.processName],
            ['APK Size', app.apkSize],
            ['Install Time', new Date(app.installTime).toLocaleString()],
            ['Last Update', new Date(app.lastUpdateTime).toLocaleString()],
            ['Data Dir', app.dataDir],
            ['Source Dir', app.sourceDir],
            ['Native Lib Dir', app.nativeLibraryDir],
        ];
        el.replaceChildren(renderTable(rows));
    }

    function renderDevice(device) {
        if (!device) return;
        const el = document.getElementById('deviceInfoContent');
        const rows = [
            ['Manufacturer', device.manufacturer],
            ['Model', device.model],
            ['Brand', device.brand],
            ['Device', device.device],
            ['Android Version', device.androidVersion + ' (API ' + device.apiLevel + ')'],
            ['Build Type', device.buildType],
            ['Hardware', device.hardware],
            ['Screen', device.screenWidthPx + ' × ' + device.screenHeightPx + ' px'],
            ['Density', device.density + 'x (' + device.densityDpi + ' dpi, ' + device.densityBucket + ')'],
            ['CPU Cores', device.cpuCores],
            ['Supported ABIs', (device.supportedAbis || []).join(', ')],
        ];
        el.replaceChildren(renderTable(rows));
    }

    function renderMemory(memory) {
        if (!memory) return;
        const el = document.getElementById('memoryInfoContent');
        const rawPct = Number(memory.heapUsagePercent);
        const pct = Number.isFinite(rawPct) ? Math.min(100, Math.max(0, rawPct)) : 0;
        const barClass = pct < 50 ? 'low' : pct < 80 ? 'medium' : 'high';

        const usage = element('div');
        usage.style.marginBottom = '12px';
        const label = element('div', 'ai-memory-label');
        label.append(element('span', '', 'Heap Usage'), element('span', '', pct + '%'));
        const bar = element('div', 'ai-memory-bar');
        const fill = element('div', 'ai-memory-bar-fill ' + barClass, pct + '%');
        fill.style.width = pct + '%';
        bar.append(fill);
        usage.append(label, bar);

        const rows = [
            ['Heap Used', memory.heapUsed],
            ['Heap Max', memory.heapMax],
            ['Heap Free', memory.heapFree],
            ['Native Heap Allocated', memory.nativeHeapAllocated],
            ['Native Heap Size', memory.nativeHeapSize],
            ['Total RAM', memory.totalRam],
            ['Available RAM', memory.availableRam],
            ['Low Memory', memory.lowMemory ? '⚠️ Yes' : '✅ No'],
            ['Total Storage', memory.totalStorage],
            ['Free Storage', memory.freeStorage],
        ];
        el.replaceChildren(usage, renderTable(rows));
    }

    function renderPermissions(perms) {
        if (!perms) return;
        const el = document.getElementById('permissionsContent');
        const list = perms.permissions || [];
        if (list.length === 0) {
            el.replaceChildren(element('div', 'ai-empty', 'No permissions declared'));
            return;
        }
        el.replaceChildren(renderPermissionList(list));
    }

    function filterPermissions(query) {
        const list = (fullData.permissions && fullData.permissions.permissions) || [];
        const filtered = query
            ? list.filter(p => p.name.toLowerCase().includes(query.toLowerCase()))
            : list;
        const el = document.getElementById('permissionsContent');
        el.replaceChildren(filtered.length
            ? renderPermissionList(filtered)
            : element('div', 'ai-empty', 'No matching permissions'));
    }

    function renderPermissionList(list) {
        const container = document.createDocumentFragment();
        list.forEach(p => {
            const item = element('div', 'ai-perm-item');
            item.append(element('span', 'ai-perm-badge ' + (p.granted ? 'granted' : 'denied'), p.granted ? 'granted' : 'denied'));
            if (p.isDangerous) item.append(element('span', 'ai-perm-badge dangerous', 'dangerous'));
            else if (p.isDangerous == null) item.append(element('span', 'ai-perm-badge', 'protection unknown'));
            item.append(element('span', 'ai-perm-name', p.shortName));
            container.append(item);
        });
        return container;
    }

    function renderComponents(comp) {
        if (!comp) return;
        const el = document.getElementById('componentsContent');
        const groups = document.createDocumentFragment();
        [
            renderComponentGroup('Activities', comp.activities, comp.activityCount),
            renderComponentGroup('Services', comp.services, comp.serviceCount),
            renderComponentGroup('Receivers', comp.receivers, comp.receiverCount),
            renderComponentGroup('Providers', comp.providers, comp.providerCount)
        ].filter(Boolean).forEach(group => groups.append(group));
        if (groups.childNodes.length) el.replaceChildren(groups);
        else el.replaceChildren(element('div', 'ai-empty', 'No components found'));
    }

    function renderComponentGroup(title, items, count) {
        if (!items || items.length === 0) return null;
        const group = element('div', 'ai-component-group');
        group.append(element('h3', '', title + ' (' + count + ')'));
        items.forEach(item => {
            const row = element('div', 'ai-component-item');
            row.append(element('span', '', item.name));
            if (item.exported) row.append(element('span', 'exported-badge', 'exported'));
            group.append(row);
        });
        return group;
    }

    function renderLibraries(libs) {
        if (!libs) return;
        const list = libs.libraries || [];
        const el = document.getElementById('librariesContent');

        // Populate category filter
        const categories = [...new Set(list.map(l => l.category))].sort();
        const select = document.getElementById('libCategoryFilter');
        if (select) {
            select.replaceChildren(new Option('All Categories (' + list.length + ')', ''));
            categories.forEach(cat => {
                const count = list.filter(l => l.category === cat).length;
                select.add(new Option(cat + ' (' + count + ')', cat));
            });
        }

        el.replaceChildren(list.length
            ? renderLibraryList(list)
            : element('div', 'ai-empty', 'No libraries detected in APK'));
    }

    function filterLibraries() {
        const list = (fullData.libraries && fullData.libraries.libraries) || [];
        const query = (document.getElementById('libSearch') || {}).value || '';
        const category = (document.getElementById('libCategoryFilter') || {}).value || '';
        const filtered = list.filter(l => {
            const matchesQuery = !query || l.coordinate.toLowerCase().includes(query.toLowerCase());
            const matchesCat = !category || l.category === category;
            return matchesQuery && matchesCat;
        });
        const el = document.getElementById('librariesContent');
        el.replaceChildren(filtered.length
            ? renderLibraryList(filtered)
            : element('div', 'ai-empty', 'No matching libraries'));
    }

    function renderLibraryList(list) {
        const container = document.createDocumentFragment();
        list.forEach(l => {
            const version = l.version ? l.version : '—';
            const item = element('div', 'ai-lib-item');
            item.append(
                element('span', 'ai-lib-category', l.category),
                element('span', 'ai-lib-coord', l.groupId + ':' + l.artifactId),
                element('span', 'ai-lib-version', version)
            );
            container.append(item);
        });
        return container;
    }

    function renderTable(rows) {
        const table = element('table', 'ai-table');
        rows.forEach(([key, val]) => {
            const row = element('tr');
            row.append(element('td', '', key), element('td', '', val != null ? val : '—'));
            table.append(row);
        });
        return table;
    }

    function element(tag, className, text) {
        const node = document.createElement(tag);
        if (className) node.className = className;
        if (text !== undefined) node.textContent = String(text == null ? '' : text);
        return node;
    }

    function setText(id, text) {
        const el = document.getElementById(id);
        if (el) el.textContent = text;
    }

})();
