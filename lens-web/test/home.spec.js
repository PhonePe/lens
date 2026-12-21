import { test, expect } from '@playwright/test';

test.skip(!process.env.LENS_URL, 'The homepage is served by the Android integration server');

test('homepage lists enabled tools with descriptions and no connection setup', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const { features, appName } = await (await request.get('/api/lens/features')).json();
    await page.goto('/');
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('What would you like to inspect?');
    await expect(page.locator('.home-feature-card')).toHaveCount(features.length);
    await expect(page).toHaveTitle(appName && appName !== 'Lens' ? `Lens - ${appName}` : 'Lens');
    if (appName && appName !== 'Lens') await expect(page.locator('.host-badge')).toHaveText(appName);
    for (const feature of features) {
        const card = page.locator(`.home-feature-card[href="${feature.href}"]`);
        await expect(card).toBeVisible();
        await expect(card.locator('.home-feature-description')).not.toBeEmpty();
        if (feature.description) await expect(card.locator('.home-feature-description')).toHaveText(feature.description);
    }
    await expect(page.locator('.hero-section, .connection-grid, .quick-stats, #uptimeValue')).toHaveCount(0);
    const firstCard = await page.locator('.home-feature-card').first().boundingBox();
    expect(firstCard.y + firstCard.height).toBeLessThan(page.viewportSize().height);
    await page.locator('.home-feature-card[href="/section/appinfo"]').click();
    await expect(page.locator('#appInfoContent')).not.toContainText('Loading...');
    await page.goto('/');
    await page.locator('.home-feature-card[href="/section/sharedpreferences"]').click();
    await expect(page.locator('.sp-container')).toBeVisible();
    expect(errors).toEqual([]);
});

test('search matches tasks, synchronizes navigation and can recover from no results', async ({ page }) => {
    await page.goto('/');
    const search = page.getByRole('searchbox', { name: 'Find a tool' });
    await search.fill('  SQL  ');
    await expect(page.locator('.home-feature-card:visible')).toHaveCount(1);
    await expect(page.locator('.home-feature-card:visible')).toContainText('Database');
    await expect(page.locator('#sidebarSearch')).toHaveValue('  SQL  ');
    await expect(page.locator('.sidebar-tile:visible')).toHaveCount(1);
    await search.fill('no such feature <script>');
    await expect(page.locator('#featureEmpty')).toBeVisible();
    await expect(page.locator('.home-group:visible')).toHaveCount(0);
    await page.getByRole('button', { name: 'Clear filters' }).click();
    await expect(search).toBeFocused();
    await expect(search).toHaveValue('');
    await expect(page.locator('#featureEmpty')).toBeHidden();
    await page.locator('#sidebarSearch').fill('memory');
    await expect(search).toHaveValue('memory');
    await expect(page.locator('.home-feature-card:visible')).toHaveCount(2);
});

test('category filters keep app features discoverable and keyboard accessible', async ({ page, request }) => {
    const { features } = await (await request.get('/api/lens/features')).json();
    const custom = features.filter(feature => feature.category === 'CUSTOM');
    test.skip(!custom.length, 'No custom features registered in this app');
    await page.goto('/');
    const filter = page.getByRole('button', { name: /^App features/ });
    await filter.focus();
    await page.keyboard.press('Enter');
    await expect(filter).toHaveAttribute('aria-pressed', 'true');
    await expect(page.locator('.home-feature-card:visible')).toHaveCount(custom.length);
    await expect(page.locator('[data-feature-group="builtin"]')).toBeHidden();
    await page.locator('.home-feature-card:visible').first().focus();
    await page.keyboard.press('Enter');
    await expect(page).not.toHaveURL(/\/$/);
    expect(new URL(page.url()).pathname).toMatch(/^\/(web|section)\//);
});

test('guide fits phone, tablet and desktop widths without horizontal scrolling', async ({ page }) => {
    for (const width of [360, 768, 1024, 1440]) {
        await page.setViewportSize({ width, height: 900 });
        await page.goto('/');
        await expect(page.locator('#featureSearch')).toBeVisible();
        const dimensions = await page.evaluate(() => ({
            content: document.documentElement.scrollWidth,
            viewport: document.documentElement.clientWidth
        }));
        expect(dimensions.content, `Overflow at ${width}px`).toBeLessThanOrEqual(dimensions.viewport);
        await expect(page.locator('.home-feature-card').first()).toBeVisible();
    }
});

test('authenticated session controls stay available but collapsed', async ({ page }) => {
    await page.route('**/api/auth/status', route => route.fulfill({ json: { authEnabled: true } }));
    await page.route('**/api/auth/clients', route => route.fulfill({ json: { clients: [], count: 0 } }));
    await page.goto('/');
    const panel = page.locator('#clientsPanel');
    await expect(panel).toBeVisible();
    await expect(panel).not.toHaveAttribute('open');
    await panel.locator('summary').click();
    await expect(page.getByRole('button', { name: /Kick All Clients/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /Log Out/ })).toBeVisible();
});

test('connected client metadata is rendered as text', async ({ page }) => {
    const payload = '<img src=x onerror="window.__clientXss = true">';
    await page.addInitScript(() => { window.__clientXss = false; });
    await page.route('**/api/auth/status', route => route.fulfill({ json: { authEnabled: true } }));
    await page.route('**/api/auth/clients', route => route.fulfill({
        json: { count: 1, clients: [{ ip: payload, userAgent: payload, loginTime: payload, lastSeen: payload, sessionId: payload }] }
    }));
    await page.goto('/');
    await expect(page.locator('#clientsPanel')).toBeVisible();
    await expect(page.locator('#clientsList')).toContainText(payload);
    await expect(page.locator('#clientsList img')).toHaveCount(0);
    expect(await page.evaluate(() => window.__clientXss)).toBe(false);
});

test('connected clients are styled by CSS classes, not inline styles', async ({ page }) => {
    await page.route('**/api/auth/status', route => route.fulfill({ json: { authEnabled: true } }));
    await page.route('**/api/auth/clients', route => route.fulfill({
        json: { count: 1, clients: [{ ip: '127.0.0.1', userAgent: 'Chrome', loginTime: '10:00', lastSeen: '10:05', sessionId: 'abc123' }] }
    }));
    await page.goto('/');
    await page.locator('#clientsPanel summary').click();
    const card = page.locator('#clientsList .home-client-card');
    await expect(card).toHaveCount(1);
    await expect(card).toHaveCSS('display', 'flex');
    await expect(card.locator('.home-client-ip')).toHaveCSS('color', 'rgb(76, 175, 80)');
    await expect(page.locator('#clientsPanel [style], #clientsPanel[style]')).toHaveCount(0);
});

test('connected clients stay hidden when the auth status request fails', async ({ page }) => {
    let clientRequests = 0;
    await page.route('**/api/auth/status', route => route.fulfill({
        status: 503,
        body: '<html>Unavailable</html>',
        contentType: 'text/html'
    }));
    await page.route('**/api/auth/clients', route => {
        clientRequests++;
        return route.fulfill({ json: { clients: [], count: 0 } });
    });
    await page.goto('/');
    await expect(page.locator('#clientsPanel')).toBeHidden();
    expect(clientRequests).toBe(0);
});

test('handles empty, legacy and untrusted custom feature descriptions', async ({ page }) => {
    let features = [];
    await page.route('**/api/lens/features', route => route.fulfill({ json: { version: 1, features } }));
    await page.goto('/');
    await expect(page.locator('#featureEmpty')).toContainText('No features are enabled');
    await expect(page.locator('#featureResults')).toHaveText('0 of 0 features');
    await expect(page.locator('#clearFeatureFilters')).toBeHidden();

    features = [
        { id: 'legacy', displayName: 'Legacy Tool', icon: '', category: 'CUSTOM', description: '' },
        { id: 'unsafe', displayName: '<Demo>', icon: '', category: 'CUSTOM', description: '"Inspect" <script>alert(1)</script> & values' }
    ];
    await page.reload();
    await expect(page.locator('.home-feature-card')).toHaveCount(2);
    await expect(page.locator('.home-feature-card').first()).toContainText('Provided by the connected app. Open Legacy Tool');
    await expect(page.locator('.home-feature-card').last()).toContainText('<script>alert(1)</script>');
    await expect(page.locator('.home-feature-card script')).toHaveCount(0);
    await expect(page.locator('[data-feature-group="builtin"]')).toHaveCount(0);
});

test('shows a feature loading error', async ({ page }) => {
    await page.route('**/api/lens/features', route => route.fulfill({ status: 500 }));
    await page.goto('/');
    await expect(page.locator('#featureError')).toContainText('Could not load features');
});
