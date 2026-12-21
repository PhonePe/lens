import { test, expect } from '@playwright/test';
import { fileBrowserResponse, fileBrowserPermission } from './filebrowser-fixture.mjs';

const appRoot = '/data/user/0/com.lens.example';

async function mockFiles(page) {
    const calls = [];
    let granted = false;
    await page.route('**/api/files/**', async route => {
        const request = route.request();
        const url = new URL(request.url());
        if (request.method() === 'POST') {
            calls.push({ path: url.pathname, query: url.search, body: request.postData() });
            if (url.pathname === '/api/files/request-permission') {
                return route.fulfill({ json: { success: true, message: 'Permission dialog opened on the device' } });
            }
            if (url.pathname === '/api/files/upload') return route.fulfill({ json: { success: true, message: 'Uploaded report.csv' } });
            return route.fulfill({ json: { success: true, message: 'Deleted notes.txt' } });
        }
        if (url.pathname === '/api/files/download') {
            calls.push({ path: url.pathname, query: url.search });
            return route.fulfill({ body: 'hello', headers: { 'Content-Disposition': 'attachment; filename="notes.txt"' } });
        }
        if (url.pathname === '/api/files/permission-status') {
            return route.fulfill({ json: { ...fileBrowserPermission, granted, success: true } });
        }
        if (granted && url.pathname === '/api/files/list' && url.searchParams.get('path').startsWith('/storage/emulated/0')) {
            return route.fulfill({ json: {
                success: true, currentPath: '/storage/emulated/0', parentPath: '', canWrite: true,
                files: [{ name: 'Download', path: '/storage/emulated/0/Download', isDirectory: true, size: 0, childCount: 4, lastModified: 0, canRead: true, canWrite: true }]
            } });
        }
        return route.fulfill({ json: fileBrowserResponse(url.pathname, url.searchParams) });
    });
    return { calls, grant: () => { granted = true; } };
}

test('File Browser bundle loads app storage and its assets', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await mockFiles(page);
    await page.goto('/section/filebrowser');
    await expect(page).toHaveURL(new RegExp(`/web/filebrowser/index\\.html#${encodeURIComponent(appRoot)}$`));
    await expect(page.locator('.sidebar-tile.active')).toContainText('File Browser');
    await expect(page.locator('#currentPath')).toHaveText(appRoot);
    await expect(page.locator('.fb-file-item')).toHaveCount(5);
    await expect(page.locator('#fileCount')).toHaveText('5');
    await expect(page.locator('#statTotal')).toHaveText('64.0 GB');
    await expect(page.locator('#statUsage')).toHaveText('25%');
    await expect(page.locator('#storageBarFill')).toHaveAttribute('style', 'width: 25%;');
    await expect(page.locator('#fileInput')).toBeHidden();
    await expect(page.locator('#btnUp')).toBeDisabled();
    for (const asset of ['css/filebrowser.css', 'js/filebrowser.js']) {
        expect((await request.get(`/web/filebrowser/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('File Browser handles non-JSON and invalid response shapes', async ({ page }) => {
    await mockFiles(page);
    await page.route('**/api/files/list?*', route => route.fulfill({ body: 'not JSON' }));
    await page.goto('/section/filebrowser');
    await expect(page.locator('#fileList')).toContainText('Could not reach the app');
    await page.route('**/api/files/list?*', route => route.fulfill({ json: [] }));
    await page.locator('#btnRefresh').click();
    await expect(page.locator('#fileList')).toContainText('Could not reach the app');
});

test('File Browser navigates folders, downloads, deletes and uploads files', async ({ page, context }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    const { calls } = await mockFiles(page);
    await page.goto('/section/filebrowser');
    await expect(page.locator('.fb-location.active')).toHaveText('📦 App data');
    const notes = page.locator('.fb-file-item', { hasText: 'notes.txt' });
    await expect(notes.locator('.fb-file-meta')).toContainText('1.2 KB');
    await expect(page.locator('.fb-file-item', { hasText: 'databases' }).locator('.fb-file-meta')).toContainText('2 items');
    await expect(page.locator('.fb-file-item', { hasText: 'config.json' }).locator('[data-delete]')).toHaveCount(0);

    await page.locator('.fb-file-item.folder', { hasText: 'databases' }).click();
    await expect(page.locator('#currentPath')).toHaveText(`${appRoot}/databases`);
    await expect(page.locator('.fb-location', { hasText: 'Databases' })).toHaveClass(/active/);
    await expect(page.locator('.fb-location', { hasText: 'Device storage' })).not.toHaveClass(/active/);
    await expect(page.locator('.fb-file-item', { hasText: 'app.db-wal' }).locator('.fb-file-icon')).toHaveText('🗄️');
    await expect(page.locator('.fb-file-item', { hasText: 'app.db' }).first().locator('.fb-file-meta')).toContainText('3.0 MB');
    await expect(page).toHaveURL(new RegExp(`#${encodeURIComponent(`${appRoot}/databases`)}$`));
    await page.locator('#btnUp').click();
    await expect(page.locator('#currentPath')).toHaveText(appRoot);
    await page.locator('.fb-file-item.folder', { hasText: 'empty' }).click();
    await expect(page.locator('#fileList')).toContainText('Empty folder');
    await page.locator('.fb-location', { hasText: 'App data' }).click();
    await expect(page.locator('.fb-file-item')).toHaveCount(5);

    await page.locator('#copyPathBtn').click();
    await expect(page.locator('.fb-toast')).toHaveText('Path copied');
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(appRoot);

    const download = page.waitForEvent('download');
    await notes.locator('[data-download]').click();
    expect((await download).suggestedFilename()).toBe('notes.txt');
    expect(calls).toContainEqual({ path: '/api/files/download', query: `?path=${encodeURIComponent(`${appRoot}/notes.txt`)}` });
    await expect(page.locator('#currentPath')).toHaveText(appRoot);

    page.once('dialog', dialog => {
        expect(dialog.message()).toBe('Delete file “notes.txt”?');
        dialog.accept();
    });
    await notes.locator('[data-delete]').click();
    await expect(page.locator('.fb-toast')).toHaveText('Deleted notes.txt');
    expect(calls).toContainEqual(expect.objectContaining({ path: '/api/files/delete', body: `path=${encodeURIComponent(`${appRoot}/notes.txt`)}` }));

    await page.locator('#fileInput').setInputFiles({ name: 'report.csv', mimeType: 'text/csv', buffer: Buffer.from('a,b\n1,2\n') });
    await expect(page.locator('.fb-toast')).toHaveText('Uploaded report.csv');
    const upload = calls.find(call => call.path === '/api/files/upload');
    expect(upload.query).toBe(`?path=${encodeURIComponent(appRoot)}`);
    expect(upload.body).toContain('filename="report.csv"');
    await expect(page.locator('#fileInput')).toHaveValue('');
    expect(errors).toEqual([]);
});

test('File Browser asks for device storage permission and opens it once granted', async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const { calls, grant } = await mockFiles(page);
    await page.goto(`/section/filebrowser#${encodeURIComponent('/missing/folder')}`);
    await expect(page.locator('#fileList')).toContainText('Can’t open this folder');
    await expect(page.locator('#fileList')).toContainText('Folder does not exist: /missing/folder');

    await expect(page.locator('.fb-location', { hasText: 'Device storage' }).locator('.fb-lock')).toBeVisible();
    await page.locator('.fb-location', { hasText: 'Device storage' }).click();
    await expect(page.locator('.fb-gate h3')).toHaveText('Permission needed for device storage');
    await expect(page.locator('#currentPath')).toHaveText('/storage/emulated/0');
    await expect(page.locator('#fileCount')).toHaveText('0');
    await page.locator('[data-perm="recheck"]').click();
    await expect(page.locator('.fb-toast.warning')).toHaveText('Still not granted');

    await page.locator('[data-perm="request"]').click();
    await expect(page.locator('.fb-toast.info')).toHaveText('Permission dialog opened on the device');
    await expect(page.locator('.fb-gate .fb-spinner')).toBeVisible();
    await expect(page.locator('[data-perm="settings"]')).toBeVisible();
    expect(calls).toContainEqual(expect.objectContaining({ path: '/api/files/request-permission', body: '{"appSettings":false}' }));

    grant();
    await page.locator('[data-perm="recheck"]').click();
    await expect(page.locator('.fb-toast')).toHaveText('✅ Access granted — loading device storage');
    await expect(page.locator('.fb-file-item', { hasText: 'Download' })).toContainText('4 items');
    await expect(page.locator('#currentPath')).toHaveText('/storage/emulated/0');
    expect(errors).toEqual([]);
});

test.describe('Android file browser', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('opens app storage and returns JSON for invalid requests', async ({ page, request }) => {
        await page.goto('/section/filebrowser');
        await expect(page).toHaveURL(/\/web\/filebrowser\/index\.html#/);
        await expect(page.locator('#currentPath')).not.toHaveText('…');
        await expect(page.locator('#fileList')).not.toContainText('Loading…');
        await expect(page.locator('#statTotal')).not.toHaveText('--');
        const status = await request.get('/api/files/permission-status');
        expect((await status.json()).success).toBe(true);

        for (const url of ['/api/files/list?path=%2Fetc', '/api/files/storage-info?path=%2Fetc', '/api/files/download?path=%2Fetc']) {
            const response = await request.get(url);
            expect(response.status()).toBeGreaterThanOrEqual(400);
            expect(response.headers()['content-type']).toContain('application/json');
            expect((await response.json()).success).toBe(false);
        }
        const malformed = await request.post('/api/files/request-permission', {
            data: '{', headers: { 'Content-Type': 'application/json' }
        });
        expect(malformed.status()).toBe(400);
        expect((await malformed.json()).success).toBe(false);
    });

    test('uploads, downloads and deletes a file in app storage', async ({ page, request }) => {
        const locations = await (await request.get('/api/files/locations')).json();
        const root = locations.defaultPath;
        const name = `lens-e2e-${Date.now()}.txt`;
        const path = `${root}/${name}`;
        try {
            await page.goto(`/section/filebrowser#${encodeURIComponent(root)}`);
            await expect(page.locator('#currentPath')).toHaveText(root);
            await page.locator('#fileInput').setInputFiles({ name, mimeType: 'text/plain', buffer: Buffer.from('lens e2e') });
            const item = page.locator('.fb-file-item', { hasText: name });
            await expect(item).toBeVisible();
            const download = await request.get(`/api/files/download?path=${encodeURIComponent(path)}`);
            expect(download.status()).toBe(200);
            expect(await download.text()).toBe('lens e2e');
            page.once('dialog', dialog => dialog.accept());
            await item.locator('[data-delete]').click();
            await expect(item).toHaveCount(0);
        } finally {
            const listing = await (await request.get(`/api/files/list?path=${encodeURIComponent(root)}`)).json();
            if (listing.files?.some(file => file.name === name)) {
                await request.post('/api/files/delete', { form: { path } });
            }
        }
    });
});
