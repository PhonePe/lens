import { test, expect } from '@playwright/test';
import { logEntries, logStatus, logSessions, logSessionDetail } from './logviewer-fixture.mjs';

test('Log Viewer bundle loads status, logs and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto('/section/logviewer');
    await expect(page).toHaveURL(/\/web\/logviewer\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Log Viewer');
    await expect(page.locator('#statusText')).not.toHaveText('Checking...');
    await expect(page.locator('#statBuffer')).toContainText('in buffer');
    await expect(page.locator('#tabBar .lv-tab').first()).toContainText('Live');
    await expect(page.locator('#logContainer .lv-line, #logContainer .lv-empty').first()).toBeVisible();
    if (!process.env.LENS_URL) await expect(page.locator('#logContainer .lv-line')).toHaveCount(logEntries.length);
    for (const asset of ['css/logviewer.css', 'js/logviewer.js']) {
        expect((await request.get(`/web/logviewer/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Log Viewer filters, controls and saved sessions', async ({ page }) => {
    let status = { ...logStatus };
    let sessions = structuredClone(logSessions);
    const writes = [];
    const saved = { ...logSessionDetail, id: 'session-2', name: 'Network timeout', entryCount: logEntries.length, entries: logEntries };
    await page.route('**/api/logs/status', route => route.fulfill({ json: status }));
    await page.route('**/api/logs/entries**', route => {
        const afterId = Number(new URL(route.request().url()).searchParams.get('afterId') || 0);
        const entries = logEntries.filter(entry => entry.id > afterId).reverse();
        return route.fulfill({ json: { entries, count: entries.length, state: status.state, totalCaptured: 4 } });
    });
    await page.route('**/api/logs/sessions', route => route.fulfill({ json: { sessions, count: sessions.length } }));
    await page.route('**/api/logs/sessions/**', route => {
        const url = new URL(route.request().url());
        if (url.pathname.endsWith('/save')) {
            writes.push(['save', url.searchParams.get('name')]);
            sessions = [{ ...saved, entries: undefined, name: url.searchParams.get('name') }, ...sessions];
            return route.fulfill({ json: { success: true, id: saved.id, message: 'Session saved' } });
        }
        if (url.pathname.endsWith('/delete')) {
            const id = url.pathname.split('/').at(-2);
            writes.push(['delete', id]);
            sessions = sessions.filter(session => session.id !== id);
            return route.fulfill({ json: { success: true } });
        }
        const id = url.pathname.split('/').at(-1);
        return route.fulfill({ json: id === saved.id ? saved : logSessionDetail });
    });
    for (const [action, state] of [['start', 'CAPTURING'], ['pause', 'PAUSED'], ['resume', 'CAPTURING'], ['stop', 'IDLE']]) {
        await page.route(`**/api/logs/${action}`, route => {
            writes.push([action]);
            status = { ...status, state };
            return route.fulfill({ json: status });
        });
    }
    await page.route('**/api/logs/clear', route => {
        writes.push(['clear']);
        return route.fulfill({ json: { success: true, message: 'Logs cleared' } });
    });
    page.on('dialog', dialog => dialog.type() === 'prompt' ? dialog.accept('Network timeout') : dialog.accept());

    await page.goto('/section/logviewer');
    const lines = page.locator('#logContainer .lv-line');
    await expect(page.locator('#tabBar [onclick]')).toHaveCount(0);
    await expect(lines).toHaveCount(4);
    await expect(page.locator('#statusText')).toHaveText('Stopped');
    await expect(page.locator('#logContainer')).toContainText('Slow response from /api/profile <1200ms>');

    await page.locator('.lv-pill', { hasText: /^W$/ }).click();
    await expect(lines).toHaveCount(2);
    await page.locator('#tagInput').fill('network');
    await expect(lines).toHaveCount(2);
    await page.locator('#searchInput').fill('timeout');
    await expect(lines).toHaveCount(1);
    await expect(lines.first()).toContainText('Request failed: timeout');

    await page.locator('.lv-tab-saved', { hasText: 'Checkout crash' }).click();
    await expect(page.locator('.lv-tab-active')).toContainText('Checkout crash');
    await expect(page.locator('#searchInput')).toHaveValue('');
    await expect(page.locator('.lv-pill.active')).toHaveText('All');
    await expect(lines).toHaveCount(2);
    await expect(page.locator('#logContainer')).toContainText('Payment sheet crashed');
    await page.locator('.lv-tab', { hasText: 'Live' }).click();
    await expect(page.locator('#searchInput')).toHaveValue('timeout');
    await expect(page.locator('.lv-pill.active')).toHaveText('W');
    await expect(lines).toHaveCount(1);

    await page.locator('#startBtn').click();
    await expect(page.locator('#statusText')).toContainText('Capturing');
    await expect(page.locator('#startBtn')).toBeDisabled();
    await page.locator('#pauseBtn').click();
    await expect(page.locator('#statusText')).toHaveText('⏸ Paused');
    await expect(page.locator('#pauseBtn')).toHaveText('▶ Resume');
    await page.locator('#pauseBtn').click();
    await expect(page.locator('#statusText')).toContainText('Capturing');
    await page.locator('#stopBtn').click();
    await expect(page.locator('#statusText')).toHaveText('Stopped');

    await page.getByRole('button', { name: '💾 Save' }).click();
    await expect(page.locator('.lv-tab-active')).toContainText('Network timeout');
    await expect(lines).toHaveCount(4);
    await page.locator('.lv-tab-active .lv-tab-close').click();
    await expect(page.locator('.lv-tab-saved', { hasText: 'Network timeout' })).toHaveCount(0);
    await expect(page.locator('.lv-tab-active')).toContainText('Live');

    await page.getByRole('button', { name: '🗑 Clear' }).click();
    await expect(page.locator('#logContainer')).toContainText('No logs yet');
    expect(writes).toEqual([['start'], ['pause'], ['resume'], ['stop'], ['save', 'Network timeout'], ['delete', 'session-2'], ['clear']]);
});

test('Log Viewer reports failed and malformed API responses', async ({ page }) => {
    const errors = [];
    page.on('console', message => { if (message.type() === 'error') errors.push(message.text()); });
    await page.route('**/api/logs/status', route => route.fulfill({ status: 503, body: '<html>Unavailable</html>', contentType: 'text/html' }));
    await page.route('**/api/logs/sessions', route => route.fulfill({ status: 503, body: 'Unavailable', contentType: 'text/plain' }));
    await page.route('**/api/logs/entries**', route => route.fulfill({ body: 'not json', contentType: 'application/json' }));
    await page.route('**/api/logs/start', route => route.fulfill({ status: 503, body: 'Unavailable' }));
    await page.goto('/section/logviewer');
    await expect(page.locator('#statusText')).toHaveText('Status unavailable');
    await expect.poll(() => errors.length).toBeGreaterThanOrEqual(3);
    page.once('dialog', dialog => dialog.accept());
    await page.locator('#startBtn').click();
    await expect.poll(() => errors.some(error => error.includes('Log Viewer action failed'))).toBeTruthy();
});

test.describe('Android Log Viewer', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('captures, pauses, saves and exports real logcat output', async ({ page, request }) => {
        const initial = await (await request.get('/api/logs/status')).json();
        const savedIds = [];
        try {
            await page.goto('/section/logviewer');
            if (initial.state !== 'IDLE') await page.locator('#stopBtn').click();
            await expect(page.locator('#statusText')).toHaveText('Stopped');
            await page.locator('#startBtn').click();
            await expect(page.locator('#statusText')).toContainText('Capturing');
            await expect(page.locator('#logContainer .lv-line').first()).toBeVisible({ timeout: 15_000 });
            await page.locator('#pauseBtn').click();
            await expect(page.locator('#statusText')).toHaveText('⏸ Paused');
            await page.locator('#pauseBtn').click();
            await expect(page.locator('#statusText')).toContainText('Capturing');

            const name = `Lens e2e ${Date.now()}`;
            page.once('dialog', dialog => dialog.accept(name));
            await page.getByRole('button', { name: '💾 Save' }).click();
            await expect(page.locator('.lv-tab-active')).toContainText(name);
            const sessions = (await (await request.get('/api/logs/sessions')).json()).sessions;
            const session = sessions.find(item => item.name === name);
            expect(session.entryCount).toBeGreaterThan(0);
            savedIds.push(session.id);
            await expect(page.locator('#logContainer .lv-line').first()).toBeVisible();

            const exported = await request.get('/api/logs/export');
            expect(exported.status()).toBe(200);
            expect((await exported.text()).length).toBeGreaterThan(0);

            await page.locator('#stopBtn').click();
            await expect(page.locator('#statusText')).toHaveText('Stopped');
        } finally {
            for (const id of savedIds) await request.post(`/api/logs/sessions/${id}/delete`);
            if (initial.state === 'IDLE') await request.post('/api/logs/stop');
            else await request.post('/api/logs/start');
        }
    });
});
