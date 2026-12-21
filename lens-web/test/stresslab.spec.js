import { test, expect } from '@playwright/test';
import { stressLabState } from './stresslab-fixture.mjs';

test('Stress Lab bundle loads process state and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const response = await request.get('/api/stresslab/state');
    expect(response.status()).toBe(200);
    const state = await response.json();
    await page.goto('/section/stresslab');
    await expect(page).toHaveURL(/\/web\/stresslab\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Stress Lab');
    await expect(page.locator('#slConnection')).toHaveText(/● Live · PID \d+/);
    await expect(page.locator('#slStatActivities')).not.toHaveText('—');
    await expect(page.locator('#slHeapLabel')).toContainText('heap (');
    if (state.tasks.length) {
        await expect(page.locator('#slStack .sl-task').first()).toContainText('Task #');
        await expect(page.locator('#slStack .sl-row.top').first()).toBeVisible();
    } else {
        await expect(page.locator('#slStack')).toContainText('No activities alive');
    }
    for (const asset of ['css/stresslab.css', 'js/stresslab.js']) {
        expect((await request.get(`/web/stresslab/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Stress Lab actions post the expected requests', async ({ page }) => {
    let state = structuredClone(stressLabState);
    let online = true;
    const writes = [];
    await page.route('**/api/stresslab/state', route => online
        ? route.fulfill({ json: state })
        : route.fulfill({ status: 503, json: { success: false } }));
    await page.route(/\/api\/stresslab\/(?!state)/, route => {
        const path = new URL(route.request().url()).pathname.replace('/api/stresslab/', '');
        const body = route.request().postDataJSON();
        writes.push([path, body]);
        if (path === 'process/dismiss') state = { ...state, processDeath: null };
        if (path === 'timeline/clear') state = { ...state, timeline: [] };
        const message = path === 'memory/trim' ? `onTrimMemory(${body.level}) dispatched · heap freed 0 B` : `${path} done`;
        return route.fulfill({ json: { success: true, message } });
    });
    const dialogs = [];
    page.on('dialog', dialog => {
        dialogs.push(dialog.message());
        return dialog.message().startsWith('Block the main thread') ? dialog.dismiss() : dialog.accept();
    });

    await page.goto('/section/stresslab');
    await expect(page.locator('#slConnection')).toHaveText('● Live · PID 4120');
    await expect(page.locator('#slStatActivities')).toHaveText('2');
    await expect(page.locator('#slStatTasks')).toHaveText('1');
    await expect(page.locator('#slStatHeap')).toHaveText('18.0 MB');
    await expect(page.locator('#slStatUptime')).toHaveText('2m 5s');
    await expect(page.locator('#slHeapLabel')).toHaveText('18.0 MB of 256.0 MB heap (7%)');
    await expect(page.locator('.sl-result.restored')).toContainText('State restored after process death');
    await expect(page.locator('.sl-task-head')).toHaveText('Task #42 · 2 activities');
    await expect(page.locator('#slTimeline .sl-tl')).toHaveCount(2);

    const details = page.locator('.sl-row[data-row="2"]');
    await expect(details.locator('.sl-pill.size-warn')).toHaveText('💾 150.0 KB');
    await details.locator('.sl-row-main strong').click();
    await expect(details).toHaveClass(/open/);
    await expect(details.locator('.sl-row-details')).toContainText('View hierarchy (inputs, scroll, focus)');
    await expect(details.locator('.sl-row-details')).toContainText('rememberSaveable (Compose)');
    await expect(details.locator('.sl-row-details')).toContainText('large — keep saved state small');

    await page.locator('.sl-chip[data-trim="running_low"]').click();
    await expect(page.locator('.sl-toast').last()).toHaveText('onTrimMemory(running_low) dispatched · heap freed 0 B');
    await details.locator('[data-action="recreate"]').click();
    await page.locator('.sl-row[data-row="1"] [data-action="pop-to"]').click();
    await page.locator('.sl-row[data-row="1"] [data-action="finish"]').click();
    await page.locator('#slAnrSeconds').fill('3');
    await page.locator('#slAnr').click();
    await page.locator('[data-action="dismiss-result"]').click();
    await expect(page.locator('#slProcessDeathResult')).toBeEmpty();
    await page.locator('#slClearTimeline').click();
    await expect(page.locator('#slTimeline')).toContainText('No events yet.');
    await page.locator('#slProcessDeath').click();
    await expect(page.locator('.sl-result.waiting')).toContainText('Waiting for the app to be reopened');

    expect(dialogs).toEqual([
        'Finish every activity above MainActivity?',
        'Finish MainActivity?',
        'Block the main thread for 3s?',
        'Send the app to the background and kill its process once state is saved?'
    ]);
    expect(writes).toEqual([
        ['memory/trim', { level: 'running_low' }],
        ['activity/recreate', { id: 2 }],
        ['activity/pop-to', { id: 1 }],
        ['activity/finish', { id: 1 }],
        ['process/dismiss', {}],
        ['timeline/clear', {}],
        ['process/death', {}]
    ]);

    online = false;
    await expect(page.locator('#slConnection')).toHaveText('● App process not running');
    await expect(page.locator('#slProcessDeath')).toBeDisabled();
    await expect(page.locator('.sl-chip').first()).toBeDisabled();
});

test.describe('Android Stress Lab', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('shows the real back stack and dispatches memory pressure', async ({ page, request }) => {
        await page.goto('/section/stresslab');
        const response = await request.get('/api/stresslab/state');
        expect(response.status()).toBe(200);
        const state = await response.json();
        await expect(page.locator('#slConnection')).toHaveText(`● Live · PID ${state.process.pid}`);
        const top = state.tasks[0].activities[0];
        const row = page.locator(`.sl-row[data-row="${top.id}"]`);
        await expect(row).toContainText(top.name);
        await row.locator('.sl-row-main strong').click();
        await expect(row.locator('.sl-row-details')).toContainText('Created ');

        await page.locator('.sl-chip[data-trim="running_low"]').click();
        await expect(page.locator('.sl-toast').last()).toContainText('onTrimMemory(running_low = 10) dispatched');
        await expect(page.locator('#slTimeline')).toContainText('onTrimMemory(running_low = 10)');
        const after = await (await request.get('/api/stresslab/state')).json();
        expect(after.process.pid).toBe(state.process.pid);
    });
});
