import { test, expect } from '@playwright/test';
import { vpnTrafficStatus, vpnTrafficEntries, vpnTrafficDetails } from './vpntraffic-fixture.mjs';

test('Network Traffic bundle loads status, traffic and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const status = await (await request.get('/api/vpntraffic/status')).json();
    const traffic = await (await request.get('/api/vpntraffic/entries?limit=500')).json();
    await page.goto('/section/vpntraffic');
    await expect(page).toHaveURL(/\/web\/vpntraffic\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Network Traffic');
    await expect(page.locator('#statusText')).not.toHaveText('Checking...');
    await expect(page.locator('#mainBtn')).toBeEnabled();
    if (status.appPackage) await expect(page.locator('#pageSubtitle')).toContainText(status.appName || status.appPackage);
    await expect(page.locator('#statTotal')).toHaveText(String(traffic.entries.length));
    await expect(page.locator('#lastUpdated')).toContainText('Updated');
    if (traffic.entries.length) await expect(page.locator('#trafficBody tr')).toHaveCount(traffic.entries.length);
    else await expect(page.locator('#emptyState')).toBeVisible();
    for (const asset of ['css/vpntraffic.css', 'js/vpntraffic.js']) {
        expect((await request.get(`/web/vpntraffic/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Network Traffic filters, details and capture controls', async ({ page, context }) => {
    let status = { ...vpnTrafficStatus };
    let traffic = structuredClone(vpnTrafficEntries);
    const writes = [];
    await context.grantPermissions(['clipboard-read', 'clipboard-write']);
    await page.route('**/api/vpntraffic/status', route => route.fulfill({ json: status }));
    await page.route('**/api/vpntraffic/entries**', route => route.fulfill({ json: traffic }));
    await page.route('**/api/vpntraffic/entry/*', route => {
        const id = route.request().url().split('/').at(-1);
        return route.fulfill({ json: vpnTrafficDetails[id] });
    });
    await page.route('**/api/vpntraffic/vpn/start', route => {
        writes.push('start');
        status = { ...status, captureState: 'ACTIVE_RECORDING', isRecording: true, isVpnActive: true };
        return route.fulfill({ json: { success: true, captureState: 'PERMISSION_NEEDED' } });
    });
    await page.route('**/api/vpntraffic/toggle', route => {
        writes.push('toggle');
        status = { ...status, captureState: status.captureState === 'ACTIVE_RECORDING' ? 'ACTIVE_PAUSED' : 'ACTIVE_RECORDING' };
        return route.fulfill({ json: status });
    });
    await page.route('**/api/vpntraffic/clear', route => {
        writes.push('clear');
        traffic = { ...traffic, entries: [], count: 0, total: 0 };
        return route.fulfill({ json: { success: true, message: 'Traffic log cleared' } });
    });
    page.on('dialog', dialog => dialog.accept());

    await page.goto('/section/vpntraffic');
    const rows = page.locator('#trafficBody tr');
    await expect(rows).toHaveCount(3);
    await expect(page.locator('#pageSubtitle')).toHaveText('Monitoring network traffic from Sandbox — no code changes needed');
    await expect(page.locator('#statHttps')).toHaveText('1');
    await expect(page.locator('#statHttp')).toHaveText('1');
    await expect(page.locator('#statDns')).toHaveText('1');
    await expect(page.locator('#statTotalBytes')).toHaveText('1.50 MB');
    await expect(page.locator('#actionBanner')).toContainText('Start Capture');
    const https = rows.filter({ hasText: 'cdn.example.test' });
    await expect(https.locator('.vt-slow-bad')).toHaveText('3400ms');
    await expect(https).toContainText('● Active');

    await page.locator('.vt-pill', { hasText: /^HTTPS$/ }).click();
    await expect(rows).toHaveCount(1);
    await page.locator('.vt-pill', { hasText: /^All$/ }).click();
    await page.locator('.vt-pill', { hasText: 'Complete' }).click();
    await expect(rows).toHaveCount(2);
    await page.locator('.vt-pill', { hasText: 'All Status' }).click();
    await page.locator('#searchInput').fill('orders');
    await expect(rows).toHaveCount(1);
    await expect(rows.first().locator('.vt-status.s2xx')).toHaveText('201');

    await rows.first().click();
    await expect(page.locator('#detailPanel')).toHaveClass(/open/);
    await expect(page.locator('#detailMethod')).toHaveText('POST');
    await expect(page.locator('#detailUrl')).toHaveText('http://api.example.test/v1/orders?source=lens');
    await expect(page.locator('#detailRequest')).toContainText('[REDACTED]');
    await expect(page.locator('#detailRequest pre')).toContainText('"qty": 2');
    await page.locator('.vt-dtab', { hasText: 'Response' }).click();
    await expect(page.locator('#detailResponse pre')).toContainText('"orderId": "A-17"');
    await page.locator('.vt-dtab', { hasText: 'cURL' }).click();
    await expect(page.locator('#curlText')).toHaveText("curl -X POST 'http://api.example.test/v1/orders?source=lens'");
    await page.locator('.vt-copy-btn').click();
    await expect(page.locator('.vt-copy-btn')).toHaveText('✅ Copied!');
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe("curl -X POST 'http://api.example.test/v1/orders?source=lens'");
    await page.locator('.vt-detail-close').click();
    await expect(page.locator('#detailPanel')).not.toHaveClass(/open/);

    await page.locator('#searchInput').fill('');
    await https.click();
    await expect(page.locator('#detailRequest')).toContainText('Request details not available for HTTPS');
    await page.locator('.vt-dtab', { hasText: 'cURL' }).click();
    await expect(page.locator('#curlText')).toContainText('# Host: cdn.example.test');
    await page.locator('#detailOverlay').click({ position: { x: 5, y: 5 } });
    await expect(page.locator('#detailPanel')).not.toHaveClass(/open/);

    await page.locator('#mainBtn').click();
    await expect(page.locator('#statusText')).toHaveText('● Recording (3)');
    await expect(page.locator('#mainBtn')).toHaveText('Pause');
    await page.locator('#mainBtn').click();
    await expect(page.locator('#statusText')).toHaveText('⏸ Paused');
    await expect(page.locator('#mainBtn')).toHaveText('Resume');

    await page.getByRole('button', { name: '🗑 Clear' }).click();
    await expect(page.locator('#emptyState')).toBeVisible();
    await expect(page.locator('#statTotal')).toHaveText('0');
    expect(writes).toEqual(['start', 'toggle', 'clear']);
});

test('Network Traffic shows server errors as text', async ({ page }) => {
    const payload = '<img src=x onerror="window.__vpnXss = true">';
    await page.addInitScript(() => { window.__vpnXss = false; });
    await page.route('**/api/vpntraffic/status', route => route.fulfill({
        json: { captureState: 'ERROR', error: payload }
    }));
    await page.route('**/api/vpntraffic/entries**', route => route.fulfill({ json: { entries: [] } }));
    await page.goto('/section/vpntraffic');
    await expect(page.locator('#actionBanner')).toContainText(payload);
    await expect(page.locator('#actionBanner img')).toHaveCount(0);
    expect(await page.evaluate(() => window.__vpnXss)).toBe(false);
});
