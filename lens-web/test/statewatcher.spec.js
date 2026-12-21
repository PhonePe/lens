import { json } from 'node:stream/consumers';
import { test, expect } from '@playwright/test';
import { stateTree, expandedState, stateHistory, stateCode } from './statewatcher-fixture.mjs';

test('State Watcher bundle loads live state, history, code and exports a snapshot', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const response = await request.get('/api/statewatcher/tree');
    expect(response.status()).toBe(200);
    const tree = await response.json();
    expect(tree.success).toBe(true);
    await page.goto('/section/statewatcher');
    await expect(page).toHaveURL(/\/web\/statewatcher\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('State Watcher');
    await expect(page.locator('#statActivities')).toHaveText(String(tree.summary.activities));
    await expect(page.locator('#componentTree')).toContainText(tree.application.name);
    for (const asset of ['css/layout.css', 'css/tabs.css', 'css/tree.css', 'css/modals.css', 'js/statewatcher.js']) {
        expect((await request.get(`/web/statewatcher/${asset}`)).status()).toBe(200);
    }
    await page.locator('#autoRefreshToggle').click();
    await expect(page.locator('#toggleSwitch')).not.toHaveClass(/active/);
    const refresh = page.waitForResponse('/api/statewatcher/tree');
    await page.getByRole('button', { name: /Refresh Now/ }).click();
    expect((await refresh).status()).toBe(200);
    await page.locator('#tab-history').click();
    await expect(page.locator('#historyContainer')).not.toBeEmpty();
    await page.locator('#tab-components').click();
    await page.locator('.sw-code-btn').first().click();
    await expect(page.locator('#codeModal .sw-code-content')).not.toBeEmpty();
    await page.keyboard.press('Escape');
    await expect(page.locator('#codeModal')).toBeHidden();
    const downloading = page.waitForEvent('download');
    await page.getByRole('button', { name: /Export Snapshot/ }).click();
    const download = await downloading;
    expect(download.suggestedFilename()).toMatch(/^state_snapshot_\d+\.json$/);
    const snapshot = await json(await download.createReadStream());
    expect(snapshot.state.application.name).toBe(tree.application.name);
    expect(Array.isArray(snapshot.recentStateChanges)).toBe(true);
    expect(errors).toEqual([]);
});

test('State Watcher expands lazy objects, searches, edits and displays history', async ({ page }) => {
    const tree = structuredClone(stateTree);
    await page.route('**/api/statewatcher/tree', route => route.fulfill({ json: tree }));
    await page.route('**/api/statewatcher/expand?*', route => route.fulfill({ json: expandedState }));
    await page.route('**/api/statewatcher/history?*', route => route.fulfill({ json: stateHistory }));
    await page.route('**/api/statewatcher/code?*', route => route.fulfill({ json: stateCode }));
    await page.route('**/api/statewatcher/edit', route => {
        const body = route.request().postDataJSON();
        expect(body.path).toBe('app.sampleCount');
        tree.application.fields[0].value = body.value;
        return route.fulfill({ json: { success: true, message: 'Field updated' } });
    });
    await page.goto('/section/statewatcher');
    await page.locator('#autoRefreshToggle').click();
    await page.locator('.sw-group-header', { hasText: 'Singletons' }).click();
    await page.locator('.sw-node-header', { hasText: 'SampleStore' }).click();
    await expect(page.locator('#node-singleton')).toContainText('Preview state');
    await page.locator('#searchInput').fill('sampleCount');
    const field = page.locator('#field-app_sampleCount');
    await expect(field).toBeVisible();
    await field.hover();
    await field.getByRole('button', { name: /Edit/ }).click();
    await page.locator('#modalInput').fill('6');
    await page.getByRole('button', { name: 'Apply', exact: true }).click();
    await expect(page.locator('#editModal')).toBeHidden();
    await expect(field.locator('.sw-field-value')).toHaveText('6');
    await page.locator('#tab-history').click();
    await expect(page.locator('#historyContainer')).toContainText('SampleViewModel');
});

test('State Watcher displays tree and edit API failures', async ({ page }) => {
    await page.route('**/api/statewatcher/tree', route => route.fulfill({
        status: 500, json: { success: false, error: 'State unavailable' }
    }));
    await page.goto('/section/statewatcher');
    await expect(page.locator('#componentTree')).toContainText('State unavailable');
    await page.route('**/api/statewatcher/tree', route => route.fulfill({ json: stateTree }));
    await page.reload();
    await page.locator('#autoRefreshToggle').click();
    const field = page.locator('#field-app_sampleCount');
    await field.hover();
    await field.getByRole('button', { name: /Edit/ }).click();
    await page.route('**/api/statewatcher/edit', route => route.fulfill({ json: { success: false, message: 'Value is no longer available' } }));
    await page.getByRole('button', { name: 'Apply', exact: true }).click();
    await expect(page.locator('.sw-toast.error')).toContainText('Value is no longer available');
    await expect(page.locator('#editModal')).toBeVisible();
});

test('State Watcher edits and restores an explicitly selected sample counter on Android', async ({ page, request }) => {
    const name = process.env.LENS_STATE_TEST_FIELD;
    test.skip(!process.env.LENS_URL || !name, 'Requires an explicitly selected disposable sample field');
    const tree = await (await request.get('/api/statewatcher/tree')).json();
    const fields = [];
    function visit(value) {
        if (!value || typeof value !== 'object') return;
        if (value.fieldPath && value.isEditable && value.name.split(' · ')[0] === name) fields.push(value);
        for (const child of Object.values(value)) visit(child);
    }
    visit(tree);
    expect(fields).toHaveLength(1);
    const field = fields[0];
    const original = field.value;
    const next = String(Number(original) + 1);
    expect(Number.isFinite(Number(original))).toBe(true);
    try {
        const invalid = await request.post('/api/statewatcher/edit', { data: { path: field.fieldPath, value: 'not-an-integer' } });
        expect(invalid.status()).toBe(400);
        expect((await invalid.json()).success).toBe(false);
        const unchanged = await (await request.get('/api/statewatcher/tree')).json();
        fields.length = 0;
        visit(unchanged);
        expect(fields).toHaveLength(1);
        expect(fields[0].value).toBe(original);

        await page.goto('/section/statewatcher');
        await page.locator('#autoRefreshToggle').click();
        await page.locator('#searchInput').fill(name);
        const row = page.locator('#field-' + field.fieldPath.replace(/[^a-zA-Z0-9]/g, '_'));
        await expect(row).toBeVisible();
        await row.hover();
        await row.getByRole('button', { name: /Edit/ }).click();
        await page.locator('#modalInput').fill(next);
        const editing = page.waitForResponse('/api/statewatcher/edit');
        await page.getByRole('button', { name: 'Apply', exact: true }).click();
        expect((await (await editing).json()).success).toBe(true);
        await expect(row.locator('.sw-field-value')).toHaveText(next);
    } finally {
        const restored = await request.post('/api/statewatcher/edit', { data: { path: field.fieldPath, value: original } });
        expect((await restored.json()).success).toBe(true);
    }
});
