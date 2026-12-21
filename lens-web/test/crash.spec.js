import { test, expect } from '@playwright/test';
import { crashLogs } from './crash-fixture.mjs';

test('Crash Logs bundle shows stats, readable stack traces and actions', async ({ page, context, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    let logs = crashLogs;
    let cleared = 0;
    await page.route('**/api/crash/list', route => route.fulfill({ json: logs }));
    await page.route('**/api/crash/clear', route => {
        cleared++;
        logs = [];
        return route.fulfill({ json: { success: true, deletedCount: 2, failedCount: 0 } });
    });
    await page.goto('/section/crash');
    await expect(page).toHaveURL(/\/web\/crash\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Crash Logs');
    await expect(page.locator('.cr-item')).toHaveCount(2);
    await expect(page.locator('#totalCrashes')).toHaveText('2');
    await expect(page.locator('#todayCrashes')).toHaveText('1');
    await expect(page.locator('#uniqueExceptions')).toHaveText('2');
    await expect(page.locator('#uniqueExceptions')).toHaveCSS('color', 'rgb(33, 150, 243)');
    const first = page.locator('.cr-item').first();
    await expect(first.locator('.cr-item-title')).toContainText('IllegalStateException');
    await expect(first.locator('.cr-item-preview')).toHaveText(crashLogs[0].log.split('\n')[0]);
    await expect(page.locator('.cr-item').nth(1).locator('.cr-item-title')).toContainText('OutOfMemoryError');

    await first.locator('.cr-item-header').click();
    await expect(first.locator('.cr-item-details')).toHaveClass(/expanded/);
    await expect(first.locator('.at-line')).toHaveCount(2);
    await expect(first.locator('.at-line').first()).toHaveText('at com.lens.example.CheckoutViewModel.submit(CheckoutViewModel.kt:42)');
    await expect(first.locator('.caused-by')).toHaveText('Caused by:');
    await first.locator('.cr-action-btn[title="Copy"]').click();
    await expect(page.locator('.cr-toast')).toHaveText('Copied to clipboard!');
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(crashLogs[0].log);

    await page.locator('#searchInput').fill('bitmap');
    await expect(page.locator('.cr-item')).toHaveCount(1);
    await expect(page.locator('#showingCount')).toHaveText('1');
    await page.locator('#clearSearchBtn').click();
    await expect(page.locator('.cr-item')).toHaveCount(2);
    await page.locator('#expandAllBtn').click();
    await expect(page.locator('.cr-item-details.expanded')).toHaveCount(2);
    await expect(page.locator('#expandAllBtn')).toHaveText('📕 Collapse All');

    const download = page.waitForEvent('download');
    await page.locator('#exportBtn').click();
    expect((await download).suggestedFilename()).toMatch(/^crash_logs_\d+\.json$/);

    page.once('dialog', dialog => dialog.accept());
    await page.locator('#clearAllBtn').click();
    await expect(page.locator('#crashContainer')).toContainText('Your app is running smoothly!');
    await expect(page.locator('#totalCrashes')).toHaveText('0');
    expect(cleared).toBe(1);
    for (const asset of ['css/crash.css', 'js/crash.js']) {
        expect((await request.get(`/web/crash/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Crash Logs does not trust a successful clear response with an HTTP failure', async ({ page }) => {
    await page.route('**/api/crash/list', route => route.fulfill({ json: crashLogs }));
    await page.route('**/api/crash/clear', route => route.fulfill({
        status: 500,
        json: { success: true, error: 'Could not clear crash logs' }
    }));
    await page.goto('/section/crash');
    page.once('dialog', dialog => dialog.accept());
    await page.locator('#clearAllBtn').click();
    await expect(page.locator('.cr-toast.error')).toHaveText('Could not clear crash logs');
    await expect(page.locator('#totalCrashes')).toHaveText(String(crashLogs.length));
});

test.describe('Android crash browser', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('serves the asset bundle and crash count without changing logs', async ({ page, request }) => {
        const count = await request.get('/api/crash/count');
        expect(count.status()).toBe(200);
        expect(typeof (await count.json()).count).toBe('number');
        const logs = await request.get('/api/crash/list');
        expect(logs.status()).toBe(200);
        expect(Array.isArray(await logs.json())).toBeTruthy();
        await page.goto('/section/crash');
        await expect(page).toHaveURL(/\/web\/crash\/index\.html$/);
        await expect(page.locator('.sidebar-tile.active')).toContainText('Crash Logs');
        await expect(page.locator('#crashContainer')).not.toContainText('Loading...');
        expect((await request.get('/web/crash/js/crash.js')).status()).toBe(200);
        expect((await request.get('/web/crash/css/crash.css')).status()).toBe(200);
    });

    test('surfaces partial deletion failures without removing real crash logs', async ({ page }) => {
        await page.route('**/api/crash/list', route => route.fulfill({ json: [] }));
        await page.route('**/api/crash/clear', route => route.fulfill({
            status: 500,
            json: { success: false, deletedCount: 1, failedCount: 1, error: 'Some crash logs could not be deleted' }
        }));
        await page.goto('/section/crash');
        page.once('dialog', dialog => dialog.accept());
        await page.locator('#clearAllBtn').click();
        await expect(page.locator('.cr-toast.error')).toHaveText('Some crash logs could not be deleted');
    });
});
