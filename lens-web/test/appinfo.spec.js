import { test, expect } from '@playwright/test';
import { report, features } from './fixture.mjs';

test('real API contract, bundle assets, navigation and every App Info tab', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const response = await request.get('/api/appinfo/full');
    expect(response.ok()).toBeTruthy();
    const data = await response.json();
    for (const field of ['app', 'device', 'memory', 'permissions', 'components', 'libraries']) expect(data[field]).toBeDefined();
    await page.goto('/section/appinfo');
    await expect(page.locator('#statAppName')).toHaveText(data.app.appName);
    await expect(page.locator('.sidebar-tile.active')).toContainText('App Info');
    await expect(page.locator('#appInfoContent')).toContainText(data.app.packageName);
    for (const tab of ['device', 'memory', 'permissions', 'components', 'libraries']) {
        await page.locator(`[data-tab="${tab}"]`).click();
        await expect(page.locator(`#tab-${tab}`)).toBeVisible();
        await expect(page.locator(`#tab-${tab}`)).not.toContainText('Loading...');
    }
    await page.locator('[data-tab="memory"]').click();
    const refreshed = page.waitForResponse('/api/appinfo/memory');
    await page.locator('#refreshMemory').click();
    expect((await refreshed).ok()).toBeTruthy();
    await expect(page.locator('#appInfoError')).toBeHidden();
    expect(await page.locator('.sidebar').evaluate(el => getComputedStyle(el).position)).toBe('fixed');
    expect(errors).toEqual([]);
});

test('filters and custom navigation work without Android', async ({ page }) => {
    await page.route('**/api/appinfo/full', route => route.fulfill({ json: report }));
    await page.route('**/api/lens/features', route => route.fulfill({ json: features }));
    await page.goto('/section/appinfo');
    await expect(page.locator('#statAppName')).toHaveText('Lens Example');
    await expect(page.locator('.sidebar-tile.custom')).toHaveText('Example Feature');
    await expect(page.locator('.sidebar-tile.custom')).toHaveAttribute('href', '/section/example');
    await page.locator('[data-tab="permissions"]').click();
    await page.locator('#permSearch').fill('camera');
    await expect(page.locator('.ai-perm-item')).toHaveCount(1);
    await expect(page.locator('#permissionsContent')).toContainText('CAMERA');
    await page.locator('[data-tab="libraries"]').click();
    await page.locator('#libCategoryFilter').selectOption('Networking');
    await expect(page.locator('.ai-lib-item')).toHaveCount(1);
    await page.locator('#libSearch').fill('missing');
    await expect(page.locator('#librariesContent')).toHaveText('No matching libraries');
});

test('unavailable SDK and permission metadata are shown explicitly', async ({ page }) => {
    const data = structuredClone(report);
    data.app.minSdk = null;
    data.app.compileSdk = null;
    data.permissions.permissions[0].isDangerous = null;
    await page.route('**/api/appinfo/full', route => route.fulfill({ json: data }));
    await page.route('**/api/lens/features', route => route.fulfill({ json: features }));
    await page.goto('/section/appinfo');
    await expect(page.locator('#appInfoContent tr').filter({ hasText: 'Min SDK' })).toContainText('—');
    await expect(page.locator('#appInfoContent tr').filter({ hasText: 'Compile SDK' })).toContainText('—');
    await page.locator('[data-tab="permissions"]').click();
    await expect(page.locator('#permissionsContent')).toContainText('protection unknown');
});

test('App Info renders server metadata as text and clamps heap percentage', async ({ page }) => {
    const data = structuredClone(report);
    const payload = '<img src=x onerror="window.__appInfoXss = true">';
    await page.addInitScript(() => { window.__appInfoXss = false; });
    data.device.model = payload;
    data.components.activities[0].name = payload;
    data.memory.heapUsagePercent = 140;
    await page.route('**/api/appinfo/full', route => route.fulfill({ json: data }));
    await page.route('**/api/lens/features', route => route.fulfill({ json: features }));
    await page.goto('/section/appinfo');
    await page.locator('[data-tab="device"]').click();
    await expect(page.locator('#deviceInfoContent')).toContainText(payload);
    await expect(page.locator('#deviceInfoContent img')).toHaveCount(0);
    await page.locator('[data-tab="components"]').click();
    await expect(page.locator('#componentsContent')).toContainText(payload);
    await expect(page.locator('#componentsContent img')).toHaveCount(0);
    await page.locator('[data-tab="memory"]').click();
    await expect(page.locator('.ai-memory-label')).toContainText('100%');
    await expect(page.locator('.ai-memory-bar-fill')).toHaveAttribute('style', 'width: 100%;');
    expect(await page.evaluate(() => window.__appInfoXss)).toBe(false);
});

test('Android serves bundle resources and preserves legacy navigation', async ({ page, request }) => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');
    const navigation = await (await request.get('/api/lens/features')).json();
    expect(navigation.version).toBe(1);
    let legacy;
    for (const feature of navigation.features) {
        const response = await request.get(feature.href, { maxRedirects: 0 });
        if (response.status() === 200) {
            legacy = feature;
            break;
        }
    }
    for (const [path, type] of [
        ['/web/appinfo/js/appinfo.js', 'javascript'],
        ['/web/appinfo/css/appinfo.css', 'text/css'],
        ['/assets/core/lens.css', 'text/css'],
        ['/assets/core/navigation.js', 'javascript']
    ]) {
        const resource = await request.get(path);
        expect(resource.status()).toBe(200);
        expect(resource.headers()['content-type']).toContain(type);
    }
    expect((await request.get('/web/appinfo/missing.js')).status()).toBe(404);
    expect((await request.get('/web/unregistered/index.html')).status()).toBe(404);
    await page.goto('/section/appinfo');
    for (const [id, selector] of [
        ['statewatcher', '#componentTree'],
        ['layoutinspector', '#treeContent'],
        ['sharedpreferences', '.sp-container'],
        ['datastore', '.ds-container'],
        ['resources', '#rbRoot .rb-tabs'],
        ['export', '#exportButton'],
        ['logviewer', '#logContainer'],
        ['stresslab', '#slStack'],
        ['vpntraffic', '.vt-table'],
        ['imagecache', '#imageGrid'],
        ['jsontools', '#inputJson'],
        ['screenmirror', '#captureBtn'],
        ['database', '#databaseSelect'],
        ['networkinterceptor', '#rulesContainer'],
        ['filebrowser', '#fileList'],
        ['crash', '#crashContainer'],
        ['cachebrowser', '#fileList']
    ]) {
        if (!navigation.features.some(feature => feature.id === id)) continue;
        await page.locator(`.sidebar-tile[href="/section/${id}"]`).click();
        if (id === 'filebrowser') {
            await expect(page).toHaveURL(/\/web\/filebrowser\/index\.html#.+$/);
            await expect(page.locator('#currentPath')).toHaveText(decodeURIComponent(new URL(page.url()).hash.slice(1)));
        } else {
            await expect(page).toHaveURL(new RegExp(`/web/${id}/index\\.html$`));
        }
        await expect(page.locator(selector)).toBeVisible();
        await expect(page.locator('.sidebar-tile.active')).toHaveAttribute('href', `/section/${id}`);
        expect((await request.get(`/web/${id}/missing.js`)).status()).toBe(404);
    }
    if (legacy) {
        await page.locator(`.sidebar-tile[href="${legacy.href}"]`).click();
        await expect(page).toHaveURL(new RegExp(`${legacy.href}$`));
        await expect(page.locator('.sidebar-tile.active')).toHaveAttribute('href', legacy.href);
        expect(await page.locator('.sidebar').evaluate(el => getComputedStyle(el).position)).toBe('fixed');
    }
    await page.locator('.sidebar-tile[href="/section/appinfo"]').click();
    await expect(page.locator('#appInfoContent')).not.toContainText('Loading...');
});

test('API failures are visible, including memory refresh', async ({ page }) => {
    await page.route('**/api/appinfo/full', route => route.fulfill({ json: report }));
    await page.route('**/api/appinfo/memory', route => route.fulfill({ status: 500, json: { error: 'Memory unavailable' } }));
    await page.goto('/section/appinfo');
    await expect(page.locator('#statAppName')).toHaveText('Lens Example');
    await page.locator('[data-tab="memory"]').click();
    await page.locator('#refreshMemory').click();
    await expect(page.getByRole('alert')).toHaveText('Memory unavailable');
    await page.route('**/api/appinfo/full', route => route.fulfill({ json: { error: 'Report unavailable' } }));
    await page.reload();
    await expect(page.locator('#appInfoError')).toHaveText('Report unavailable');
});
