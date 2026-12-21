import { test, expect } from '@playwright/test';
import { cacheResponse } from './cachebrowser-fixture.mjs';

const cacheRoot = '/data/user/0/com.lens.example/cache';

test('Cache Browser bundle browses, searches, previews and deletes cache files', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const posts = [];
    await page.route('**/api/cache/**', route => {
        const url = new URL(route.request().url());
        if (route.request().method() === 'POST') {
            posts.push({ path: url.pathname, body: route.request().postData() });
            return route.fulfill({ json: { success: true } });
        }
        if (url.pathname === '/api/cache/view' && url.searchParams.get('path').endsWith('session.log')) {
            return route.fulfill({ json: { content: 'x'.repeat(10001), path: url.searchParams.get('path') } });
        }
        return route.fulfill({ json: cacheResponse(url.pathname, url.searchParams) });
    });
    await page.goto('/section/cachebrowser');
    await expect(page).toHaveURL(/\/web\/cachebrowser\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Cache Browser');
    await expect(page.locator('#statFiles')).toHaveText('3');
    await expect(page.locator('#statDirs')).toHaveText('1');
    await expect(page.locator('#statSize')).toHaveText('2.2 KB');
    await expect(page.locator('#currentPath')).toHaveText(cacheRoot);
    await expect(page.locator('.cb-file-name')).toHaveText(['images', 'response.json', 'session.log']);
    await expect(page.locator('#searchInfo')).toBeHidden();

    await page.locator('.cb-file-item.folder', { hasText: 'images' }).click();
    await expect(page.locator('#currentPath')).toHaveText(`${cacheRoot}/images`);
    await expect(page.locator('.cb-file-item', { hasText: 'avatar.png' }).locator('.cb-file-icon')).toHaveText('🖼️');
    await page.locator('#btnGoBack').click();
    await expect(page.locator('.cb-file-item')).toHaveCount(3);

    await page.locator('.cb-file-item', { hasText: 'session.log' }).getByTitle('View').click();
    await expect(page.locator('.cb-modal h3')).toHaveText('session.log');
    expect(await page.locator('.cb-modal pre').textContent()).toBe('x'.repeat(10000) + '\n\n... (truncated)');
    await page.locator('.cb-modal-close').click();
    await expect(page.locator('.cb-modal')).toHaveCount(0);

    await page.locator('#searchInput').fill('PNG');
    await expect(page.locator('#searchInfo')).toBeVisible();
    await expect(page.locator('#searchInfo')).toHaveText('Found 1 result for "PNG"');
    await expect(page.locator('.cb-highlight')).toHaveText('png');
    await expect(page.locator('.cb-file-path')).toHaveText(`${cacheRoot}/images/avatar.png`);
    await page.locator('#clearSearchBtn').click();
    await expect(page.locator('#searchInfo')).toBeHidden();

    page.once('dialog', dialog => dialog.accept());
    await page.locator('.cb-file-item', { hasText: 'response.json' }).getByTitle('Delete').click();
    await expect(page.locator('.cb-toast')).toHaveText('Deleted successfully!');
    page.once('dialog', dialog => dialog.accept());
    await page.locator('#btnClearAll').click();
    await expect(page.locator('.cb-toast')).toHaveText('Cache cleared successfully!');
    expect(posts).toEqual([
        { path: '/api/cache/delete', body: JSON.stringify({ path: `${cacheRoot}/response.json` }) },
        { path: '/api/cache/clear-all', body: null }
    ]);
    for (const asset of ['css/layout.css', 'css/modals.css', 'js/cachebrowser.js']) {
        expect((await request.get(`/web/cachebrowser/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Cache Browser renders server metadata and file previews as text', async ({ page }) => {
    const payload = '<img src=x onerror="window.__cacheXss = true">';
    await page.addInitScript(() => { window.__cacheXss = false; });
    await page.route('**/api/cache/stats', route => route.fulfill({ json: { totalFiles: 1, totalDirectories: 0, readableTotalSize: payload } }));
    await page.route('**/api/cache/list?*', route => route.fulfill({ json: {
        cacheDirectory: payload,
        files: [{ name: payload, path: payload, isDirectory: false, readableSize: payload, lastModifiedFormatted: payload, mimeType: payload }]
    } }));
    await page.route('**/api/cache/view?*', route => route.fulfill({ json: { content: payload } }));
    await page.goto('/section/cachebrowser');
    await expect(page.locator('.cb-file-name')).toHaveText(payload);
    await expect(page.locator('.cb-file-meta')).toContainText(payload);
    await expect(page.locator('#fileList img')).toHaveCount(0);
    await expect(page.locator('[onclick]')).toHaveCount(0);
    await page.locator('.cb-file-item').getByTitle('View').click();
    await expect(page.locator('.cb-modal h3')).toHaveText(payload);
    await expect(page.locator('.cb-modal pre')).toHaveText(payload);
    await expect(page.locator('.cb-modal img')).toHaveCount(0);
    expect(await page.evaluate(() => window.__cacheXss)).toBe(false);
});

test.describe('Android cache browser', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('serves the feature bundle and rejects paths outside the cache', async ({ request }) => {
        const page = await request.get('/section/cachebrowser');
        expect(page.url()).toContain('/web/cachebrowser/index.html');
        expect(page.status()).toBe(200);
        for (const resource of ['js/cachebrowser.js', 'css/layout.css', 'css/modals.css']) {
            expect((await request.get('/web/cachebrowser/' + resource)).status()).toBe(200);
        }
        for (const endpoint of ['list', 'view', 'download']) {
            const response = await request.get('/api/cache/' + endpoint, { params: { path: '../shared_prefs' } });
            expect(response.status()).toBe(400);
            expect((await response.json()).error).toBeTruthy();
        }
        const deletion = await request.post('/api/cache/delete', { data: { path: '../shared_prefs' } });
        expect(deletion.status()).toBe(400);
        expect((await deletion.json()).error).toBeTruthy();
        const malformed = await request.post('/api/cache/delete', {
            headers: { 'Content-Type': 'application/json' },
            data: '{'
        });
        expect(malformed.status()).toBe(400);
        expect((await malformed.json()).error).toBeTruthy();
    });

    test('browses, searches, previews and deletes a test cache file', async ({ page }) => {
        const fixture = process.env.LENS_CACHE_TEST_DIR;
        test.skip(!fixture, 'Requires a disposable cache fixture');
        await page.goto('/section/cachebrowser');
        await expect(page.locator('.sidebar-tile.active')).toContainText('Cache Browser');
        await page.locator('.cb-file-item.folder').filter({ hasText: fixture }).click();
        await expect(page.locator('#currentPath')).toContainText(fixture);
        await expect(page.locator('.cb-file-name')).toContainText('review-file.txt');
        await page.locator('.cb-file-item').filter({ hasText: 'review-file.txt' }).getByTitle('View').click();
        await expect(page.locator('.cb-modal pre')).toHaveText('Cache browser review test');
        await page.locator('.cb-modal-close').click();
        await page.locator('#searchInput').fill('review-file.txt');
        await expect(page.locator('#searchInfo')).toContainText('1 result');
        await page.locator('#clearSearchBtn').click();
        await expect(page.locator('.cb-file-name')).toContainText('review-file.txt');
        page.once('dialog', dialog => dialog.accept());
        await page.locator('.cb-file-item').filter({ hasText: 'review-file.txt' }).getByTitle('Delete').click();
        await expect(page.locator('#fileList')).toContainText('This cache directory is empty');
        await page.locator('#btnGoBack').click();
        await expect(page.locator('.cb-file-name').filter({ hasText: fixture })).toBeVisible();
    });
});
