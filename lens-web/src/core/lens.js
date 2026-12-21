let featureQuery = '';
let featureCategory = 'all';
let featuresLoaded = false;

function node(tag, className, text) {
    const result = document.createElement(tag);
    if (className) result.className = className;
    if (text !== undefined) result.textContent = text;
    return result;
}

function renderFeatureGuide(data) {
    if (data.appName && data.appName !== 'Lens') {
        document.title = 'Lens - ' + data.appName;
        const badge = document.querySelector('.host-badge');
        badge.textContent = data.appName;
        badge.hidden = false;
    }
    const catalogue = document.getElementById('featureCatalogue');
    const filters = document.querySelector('.home-filters');
    const categories = [
        ['builtin', 'BUILT_IN', 'Android tools', 'Android Tools', 'Inspect the running app, its data and the Android environment.'],
        ['custom', 'CUSTOM', 'App features', 'App Features', "Tools added by this app's developers for app-specific workflows."]
    ];

    function addFilter(category, label, count) {
        const button = node('button', 'home-filter', label);
        button.type = 'button';
        button.dataset.categoryFilter = category;
        button.setAttribute('aria-pressed', String(category === featureCategory));
        button.append(node('span', '', String(count)));
        button.addEventListener('click', () => {
            featureCategory = category;
            filterFeatures();
        });
        filters.append(button);
    }

    addFilter('all', 'All features', data.features.length);
    for (const [category, apiCategory, label, title, description] of categories) {
        const features = data.features.filter(feature => feature.category === apiCategory);
        if (!features.length) continue;
        addFilter(category, label, features.length);
        const group = node('section', 'home-group');
        group.dataset.featureGroup = category;
        group.setAttribute('aria-labelledby', category + '-heading');
        const heading = node('div', 'home-group-heading');
        const titleNode = node('h2', '', title);
        titleNode.id = category + '-heading';
        heading.append(titleNode, node('span', 'home-group-count', String(features.length)));
        group.append(heading, node('p', 'home-group-description', description));
        const grid = node('div', 'home-feature-grid');
        for (const feature of features) {
            const card = node('a', 'home-feature-card ' + category);
            card.href = '/section/' + encodeURIComponent(feature.id);
            card.dataset.featureCategory = category;
            card.dataset.featureSearch = feature.displayName + ' ' + (feature.description || '');
            card.setAttribute('aria-labelledby', 'feature-' + feature.id + '-title');
            card.setAttribute('aria-describedby', 'feature-' + feature.id + '-description');
            const cardHeading = node('div', 'home-card-heading');
            const icon = node('span', 'home-feature-icon', feature.icon);
            icon.setAttribute('aria-hidden', 'true');
            const name = node('h3', '', feature.displayName);
            name.id = 'feature-' + feature.id + '-title';
            cardHeading.append(icon, name);
            const detail = node('p', 'home-feature-description', feature.description ||
                'Provided by the connected app. Open ' + feature.displayName + ' to explore its tools.');
            detail.id = 'feature-' + feature.id + '-description';
            const open = node('span', 'home-feature-open', 'Open tool');
            const arrow = node('span', '', '→');
            arrow.setAttribute('aria-hidden', 'true');
            open.append(arrow);
            card.append(cardHeading, detail, open);
            grid.append(card);
        }
        group.append(grid);
        catalogue.insertBefore(group, document.getElementById('featureEmpty'));
    }
    const empty = document.getElementById('featureEmpty');
    if (!data.features.length) {
        empty.querySelector('h2').textContent = 'No features are enabled';
        empty.querySelector('p').textContent = "Enable tools in the app's Lens configuration to see them here.";
        document.getElementById('clearFeatureFilters').hidden = true;
    }
    featuresLoaded = true;
    filterFeatures();
}

function showFeatureError(error) {
    const message = document.getElementById('featureError');
    message.textContent = 'Could not load features: ' + error.message;
    message.hidden = false;
    document.getElementById('featureResults').textContent = 'Features unavailable';
}

if (window.lensNavigationData) renderFeatureGuide(window.lensNavigationData);
else if (window.lensNavigationError) showFeatureError(window.lensNavigationError);
else {
    document.addEventListener('lens:navigation-loaded', event => renderFeatureGuide(event.detail), { once: true });
    document.addEventListener('lens:navigation-error', event => showFeatureError(event.detail), { once: true });
}

function filterSidebar(query) {
    featureQuery = query.trim().toLowerCase();
    document.getElementById('sidebarSearch').value = query;
    document.getElementById('featureSearch').value = query;
    filterFeatures();
}

function filterFeatures() {
    const terms = featureQuery.split(/\s+/).filter(Boolean);
    document.querySelectorAll('[data-feature-search]').forEach(item => {
        const text = item.dataset.featureSearch.toLowerCase();
        const categoryMatches = featureCategory === 'all' || item.dataset.featureCategory === featureCategory;
        item.hidden = !categoryMatches || !terms.every(term => text.includes(term));
    });

    if (!featuresLoaded) return;
    const cards = [...document.querySelectorAll('.home-feature-card')];
    const visibleCount = cards.filter(card => !card.hidden).length;
    document.getElementById('featureResults').textContent = visibleCount + ' of ' + cards.length + ' features';
    document.getElementById('featureEmpty').hidden = visibleCount > 0;

    document.querySelectorAll('[data-feature-group]').forEach(group => {
        const count = group.querySelectorAll('.home-feature-card:not([hidden])').length;
        group.hidden = count === 0;
        group.querySelector('.home-group-count').textContent = count;
    });
    document.querySelectorAll('[data-category-filter]').forEach(button => {
        button.setAttribute('aria-pressed', String(button.dataset.categoryFilter === featureCategory));
    });
}

document.getElementById('clearFeatureFilters')?.addEventListener('click', () => {
    featureCategory = 'all';
    filterSidebar('');
    document.getElementById('featureSearch').focus();
});

// ── Connected Clients ──────────────────────────────────────────
function loadAuthStatus() {
    fetch('/api/auth/status')
        .then(async r => {
            if (!r.ok) throw new Error('HTTP ' + r.status);
            return r.json();
        })
        .then(d => {
            if (d.authEnabled) {
                document.getElementById('clientsPanel').hidden = false;
                loadClients();
            }
        })
        .catch(() => {});
}

function loadClients() {
    fetch('/api/auth/clients')
        .then(async r => {
            if (!r.ok) throw new Error('HTTP ' + r.status);
            return r.json();
        })
        .then(d => {
            const el = document.getElementById('clientsList');
            if (!d.clients || d.count === 0) {
                el.innerHTML = '<p class="home-clients-empty">No active sessions.</p>';
                return;
            }
            const list = document.createElement('div');
            list.className = 'home-client-list';
            d.clients.forEach(c => {
                const card = document.createElement('div');
                card.className = 'home-client-card';
                const details = document.createElement('div');
                const ip = document.createElement('div');
                ip.className = 'home-client-ip';
                ip.textContent = '📡 ' + (c.ip || '');
                const userAgent = document.createElement('div');
                userAgent.className = 'home-client-meta';
                userAgent.textContent = c.userAgent || '';
                const times = document.createElement('div');
                times.className = 'home-client-meta home-client-times';
                times.textContent = 'Login: ' + (c.loginTime || '') + ' · Last seen: ' + (c.lastSeen || '');
                details.append(ip, userAgent, times);
                const sessionId = document.createElement('div');
                sessionId.className = 'home-client-id';
                sessionId.textContent = c.sessionId || '';
                card.append(details, sessionId);
                list.append(card);
            });
            el.replaceChildren(list);
        })
        .catch(() => {});
}

async function revokeAll() {
    if (!confirm('Kick all connected clients? They will need to re-enter the PIN.')) return;
    await fetch('/api/auth/revoke-all', { method: 'POST' });
    alert('All sessions revoked.');
    loadClients();
}

async function doLogout() {
    await fetch('/api/auth/logout', { method: 'POST' });
    window.location.href = '/login';
}

// Load on startup
loadAuthStatus();
// Refresh clients every 15 s
setInterval(() => {
    if (!document.getElementById('clientsPanel').hidden) {
        loadClients();
    }
}, 15000);
