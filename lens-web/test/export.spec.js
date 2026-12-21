import { test, expect } from '@playwright/test';
import { exportList } from './export-fixture.mjs';

test('Export bundle loads history and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const exports = await (await request.get('/api/export/list')).json();
    await page.goto('/section/export');
    await expect(page).toHaveURL(/\/web\/export\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Export Info');
    await expect(page.locator('#totalExports')).toHaveText(String(exports.length));
    await expect(page.locator('#showingCount')).toHaveText(String(exports.length));
    await expect(page.locator('#exportContainer .ex-item')).toHaveCount(exports.length);
    if (!exports.length) await expect(page.locator('#exportContainer')).toContainText('No exports yet');
    for (const asset of ['css/export.css', 'js/export.js']) {
        expect((await request.get(`/web/export/${asset}`)).status()).toBe(200);
    }
    await expect(page.locator('#exportProgress')).toBeHidden();
    expect(errors).toEqual([]);
});

test('Export creates, downloads, deletes and clears through the API', async ({ page }) => {
    let exports = structuredClone(exportList);
    const writes = [];
    await page.route('**/api/export/list', route => route.fulfill({ json: exports }));
    await page.route('**/api/export/create', async route => {
        writes.push(['create']);
        await new Promise(resolve => setTimeout(resolve, 300));
        exports = [{ fileName: 'lens_debug_2024-12-07_08-00-00.zip', timestamp: '2024-12-07_08-00-00' }, ...exports];
        return route.fulfill({ json: { success: true, fileName: exports[0].fileName, logsAdded: true, errors: [] } });
    });
    await page.route('**/api/export/download/**', route => route.fulfill({
        body: Buffer.from('504b0304', 'hex'), headers: { 'Content-Type': 'application/zip' }
    }));
    await page.route('**/api/export/delete', route => {
        const fileName = new URLSearchParams(route.request().postData()).get('fileName');
        writes.push(['delete', fileName]);
        exports = exports.filter(item => item.fileName !== fileName);
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/export/clear', route => {
        writes.push(['clear']);
        exports = [];
        return route.fulfill({ json: { success: true } });
    });
    page.on('dialog', dialog => dialog.accept());

    await page.goto('/section/export');
    const first = page.locator('.ex-item').filter({ hasText: 'lens_debug_2024-12-06_14-30-45.zip' });
    await expect(first).toContainText('06 Dec 2024, 14:30:45');

    await page.locator('#exportButton').click();
    await expect(page.locator('#exportButton')).toBeDisabled();
    await expect(page.locator('#exportProgress')).toBeVisible();
    await expect(page.locator('.ex-toast')).toContainText('Export created successfully!');
    await expect(page.locator('#exportButton')).toBeEnabled();
    await expect(page.locator('#exportButton')).toHaveText('🚀 EXPORT NOW');
    await expect(page.locator('#totalExports')).toHaveText('3');

    const download = page.waitForEvent('download');
    await first.locator('[data-action="download"]').click();
    expect((await download).suggestedFilename()).toBe('lens_debug_2024-12-06_14-30-45.zip');

    await first.locator('[data-action="delete"]').click();
    await expect(page.locator('.ex-toast')).toContainText('Export deleted!');
    await expect(page.locator('.ex-item')).toHaveCount(2);

    await page.locator('#clearAllBtn').click();
    await expect(page.locator('.ex-toast')).toContainText('All exports cleared!');
    await expect(page.locator('#exportContainer')).toContainText('No exports yet');
    await expect(page.locator('#showingCount')).toHaveText('0');
    expect(writes).toEqual([['create'], ['delete', 'lens_debug_2024-12-06_14-30-45.zip'], ['clear']]);
});

test('Export shows a collection failure', async ({ page }) => {
    await page.route('**/api/export/create', route => route.fulfill({
        status: 500,
        json: { success: false, error: 'Failed to collect logcat', errors: ['Failed to collect logcat'] }
    }));
    await page.goto('/section/export');
    await page.locator('#exportButton').click();
    await expect(page.locator('.ex-toast.error')).toContainText('Failed to collect logcat');
});

test.describe('Android export', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('creates, downloads and deletes only its own export', async ({ page, request }) => {
        await page.goto('/section/export');
        await expect(page.locator('#exportContainer')).not.toContainText('Loading...');

        const createdResponse = page.waitForResponse(response =>
            response.url().endsWith('/api/export/create') && response.request().method() === 'POST'
        );
        await page.locator('#exportButton').click();
        const response = await createdResponse;
        const created = await response.json();
        expect(response.status(), created.error).toBe(200);
        expect(created.success).toBe(true);
        expect(created.logsAdded).toBe(true);
        expect(created.errors).toEqual([]);
        const name = created.fileName;
        try {
            const item = page.locator('.ex-item').filter({ hasText: name });
            await expect(item).toBeVisible();
            const downloadPromise = page.waitForEvent('download');
            await item.locator('[data-action="download"]').click();
            const download = await downloadPromise;
            expect(download.suggestedFilename()).toBe(name);
            const downloaded = await request.get(`/api/export/download/${encodeURIComponent(name)}`);
            expect(downloaded.status()).toBe(200);
            expect((await downloaded.body()).subarray(0, 4).toString('hex')).toBe('504b0304');

            const rejected = await request.post('/api/export/delete', { form: { filePath: '/data/local/tmp/not-an-export.zip' } });
            expect(rejected.status()).toBe(404);
            expect((await rejected.json()).success).toBe(false);
            page.once('dialog', dialog => dialog.accept());
            await item.locator('[data-action="delete"]').click();
            await expect(item).toHaveCount(0);
            expect((await request.get(`/api/export/download/${encodeURIComponent(name)}`)).status()).toBe(404);
        } finally {
            await request.post('/api/export/delete', { form: { fileName: name } });
        }
    });
});
