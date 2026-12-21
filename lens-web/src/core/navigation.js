async function loadNavigation() {
    const sidebar = document.getElementById('lensSidebar');
    try {
        const response = await fetch('/api/lens/features');
        if (!response.ok) throw new Error('Navigation request failed: HTTP ' + response.status);
        const data = await response.json();
        if (data.version !== 1 || !Array.isArray(data.features)) throw new Error('Unsupported Lens feature contract');
        const columns = document.createElement('div');
        columns.className = 'sidebar-columns';
        for (const [category, label] of [['BUILT_IN', 'Android Tools'], ['CUSTOM', 'App Features']]) {
            const features = data.features.filter(feature => feature.category === category);
            if (!features.length) continue;
            const column = document.createElement('div');
            column.className = 'sidebar-col ' + (category === 'CUSTOM' ? 'custom-col' : 'builtin-col');
            const header = document.createElement('div');
            header.className = 'sidebar-col-header' + (category === 'CUSTOM' ? ' custom' : '');
            const title = document.createElement('span');
            title.textContent = label;
            const count = document.createElement('span');
            count.className = 'sidebar-col-count';
            count.textContent = features.length;
            header.append(title, count);
            const grid = document.createElement('div');
            grid.className = 'sidebar-col-grid';
            for (const feature of features) {
                const link = document.createElement('a');
                link.href = '/section/' + encodeURIComponent(feature.id);
                link.className = 'sidebar-tile' + (category === 'CUSTOM' ? ' custom' : '') +
                    (feature.id === document.body.dataset.feature ? ' active' : '');
                link.dataset.featureCategory = category === 'CUSTOM' ? 'custom' : 'builtin';
                link.dataset.featureSearch = feature.displayName + ' ' + (feature.description || '');
                const icon = document.createElement('span');
                icon.className = 'sidebar-tile-icon';
                icon.textContent = feature.icon;
                const name = document.createElement('span');
                name.className = 'sidebar-tile-label';
                name.textContent = feature.displayName;
                link.append(icon, name);
                grid.append(link);
            }
            column.append(header, grid);
            columns.append(column);
        }
        sidebar.append(columns);
        window.lensNavigationData = data;
        document.dispatchEvent(new CustomEvent('lens:navigation-loaded', { detail: data }));
    } catch (error) {
        console.error('Lens navigation:', error);
        const message = document.createElement('p');
        message.setAttribute('role', 'alert');
        message.textContent = error.message;
        sidebar.append(message);
        window.lensNavigationError = error;
        document.dispatchEvent(new CustomEvent('lens:navigation-error', { detail: error }));
    }
}
loadNavigation();
