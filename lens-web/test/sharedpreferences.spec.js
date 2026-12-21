import { test, expect } from '@playwright/test';
import { preferences, preferenceChanges } from './sharedpreferences-fixture.mjs';

test('Standalone preview rejects platform writes', async ({ request }) => {
    test.skip(!!process.env.LENS_URL, 'Never send preview mutation checks to a real device');
    for (const path of ['/api/statewatcher/edit', '/api/layoutinspector/edit', '/api/sharedprefs/add']) {
        const response = await request.post(path, { data: {} });
        expect(response.status()).toBe(405);
        expect((await response.json()).error).toBe('The standalone preview is read-only');
    }
});

test('SharedPreferences bundle loads files, filters, JSON editor and export', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const data = await (await request.get('/api/sharedprefs/all')).json();
    expect(Array.isArray(data)).toBe(true);
    await page.goto('/section/sharedpreferences');
    await expect(page).toHaveURL(/\/web\/sharedpreferences\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('SharedPreferences');
    await expect(page.locator('#statEntries')).toHaveText(String(data.length));
    for (const asset of ['css/layout.css', 'css/sidebar.css', 'css/content.css', 'css/modals.css', 'js/sharedpreferences.js']) {
        expect((await request.get(`/web/sharedpreferences/${asset}`)).status()).toBe(200);
    }
    for (const modal of ['editModal', 'deleteModal', 'diffModal', 'addKeyModal']) {
        await expect(page.locator('#' + modal)).toBeHidden();
    }
    const first = data.find(preference => preference.type === 'String');
    expect(first).toBeTruthy();
    await page.locator('#fileSearch').fill(first.fileName);
    await page.locator('#fileList .sp-file-item').filter({ hasText: first.fileName }).click();
    await page.locator('#typeFilter').selectOption('String');
    await page.locator('#searchInput').fill(first.key);
    const row = page.locator('.sp-pref-card').filter({ has: page.locator('.sp-pref-key', { hasText: first.key }) }).first();
    await expect(row).toBeVisible();
    await row.getByRole('button', { name: /Edit/ }).click();
    await expect(page.locator('#modalTextarea')).toHaveValue(first.value);
    await page.keyboard.press('Escape');
    await expect(page.locator('#editModal')).toBeHidden();
    await page.locator('#sortBy').selectOption('size');
    const downloading = page.waitForEvent('download');
    await page.locator('#exportBtn').click();
    const download = await downloading;
    expect(download.suggestedFilename()).toMatch(/^shared_preferences_\d{4}-\d{2}-\d{2}\.json$/);
    const stream = await download.createReadStream();
    let content = '';
    for await (const chunk of stream) content += chunk;
    const exported = JSON.parse(content);
    expect(exported.length).toBe(data.filter(preference => preference.fileName === first.fileName).length);
    expect(exported.every(preference => preference.fileName === first.fileName)).toBe(true);
    await page.locator('#clearFiltersBtn').click();
    await expect(page.locator('#showingCount')).toHaveText(String(data.length));
    expect(errors).toEqual([]);
});

test('SharedPreferences edits JSON, inspects diffs, adds and confirms deletion', async ({ page }) => {
    let data = structuredClone(preferences);
    await page.route('**/api/sharedprefs/all', route => route.fulfill({ json: data }));
    await page.route('**/api/sharedprefs/recent-changes', route => route.fulfill({ json: preferenceChanges }));
    await page.route('**/api/sharedprefs/key-exists?*', route => route.fulfill({ json: { exists: false } }));
    await page.route('**/api/sharedprefs/update', route => {
        const body = new URLSearchParams(route.request().postData());
        data.find(preference => preference.key === body.get('key')).value = body.get('value');
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/sharedprefs/add', route => {
        const body = new URLSearchParams(route.request().postData());
        data.push({ fileName: body.get('fileName'), key: body.get('key'), value: body.get('value'), type: body.get('valueType') });
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/sharedprefs/delete', route => {
        const body = new URLSearchParams(route.request().postData());
        data = data.filter(preference => preference.key !== body.get('key'));
        return route.fulfill({ json: { success: true } });
    });
    await page.goto('/section/sharedpreferences');
    const profile = page.locator('.sp-pref-card', { hasText: 'profile' });
    await profile.getByRole('button', { name: /Edit/ }).click();
    await page.locator('#beautifyBtn').click();
    await expect(page.locator('#modalTextarea')).toHaveValue('{\n  "name": "Preview"\n}');
    await page.locator('#minifyBtn').click();
    await page.locator('#modalTextarea').fill('{"name":"Updated"}');
    await page.locator('#saveBtn').click();
    await expect(profile).toContainText('Updated');
    await page.locator('#recentChangesList').getByRole('button', { name: /View Diff/ }).first().click();
    await expect(page.locator('#diffOldValue')).toHaveText('light');
    await expect(page.locator('#diffNewValue')).toHaveText('dark');
    await page.keyboard.press('Escape');
    await page.locator('#addKeyBtn').click();
    await page.locator('#addKeyFile').selectOption('preview_settings');
    await page.locator('#addKeyName').fill('new_flag');
    await page.locator('#addKeyType').selectOption('Boolean');
    await expect(page.locator('#valueInputGroup')).toBeHidden();
    await page.locator('#addKeyBooleanValue').selectOption('false');
    await page.locator('#addKeySubmitBtn').click();
    const added = page.locator('.sp-pref-card', { hasText: 'new_flag' });
    await expect(added).toContainText('false');
    await added.getByRole('button', { name: '🗑️', exact: true }).click();
    await expect(page.locator('#deleteKey')).toHaveText('new_flag');
    await page.locator('#confirmDeleteBtn').click();
    await expect(added).toHaveCount(0);
});

test('SharedPreferences displays API failures and rejects invalid integers', async ({ page }) => {
    await page.route('**/api/sharedprefs/all', route => route.fulfill({ status: 503, json: { error: 'Preferences unavailable' } }));
    await page.goto('/section/sharedpreferences');
    await expect(page.locator('#prefsContainer')).toContainText('Error Loading');
    await page.route('**/api/sharedprefs/all', route => route.fulfill({ json: preferences }));
    await page.locator('#refreshBtn').click();
    await page.locator('.sp-pref-card', { hasText: 'theme' }).getByRole('button', { name: /Edit/ }).click();
    await page.route('**/api/sharedprefs/update', route => route.fulfill({ json: { success: false } }));
    await page.locator('#saveBtn').click();
    await expect(page.locator('.sp-toast.error')).toContainText('Failed to update');
    await expect(page.locator('#editModal')).toBeVisible();
    await page.keyboard.press('Escape');
    await page.locator('#addKeyBtn').click();
    await page.locator('#addKeyFile').selectOption('preview_settings');
    await page.locator('#addKeyName').fill('invalid_number');
    await page.locator('#addKeyType').selectOption('Int');
    await page.locator('#addKeyValue').fill('2147483648');
    await page.locator('#addKeySubmitBtn').click();
    await expect(page.locator('#addKeyValueError')).toContainText('valid integer');
    await expect(page.locator('#addKeyModal')).toBeVisible();
});

test('SharedPreferences renders untrusted values as text without inline handlers', async ({ page }) => {
    const payload = '<img src=x onerror="window.__prefsXss = true">';
    await page.addInitScript(() => { window.__prefsXss = false; });
    await page.route('**/api/sharedprefs/all', route => route.fulfill({
        json: [{ fileName: payload, key: payload, value: payload, type: 'String' }]
    }));
    await page.route('**/api/sharedprefs/recent-changes', route => route.fulfill({
        json: [{
            fileName: payload,
            key: payload,
            oldValue: payload,
            newValue: payload,
            changeType: 'edit',
            timestamp: Date.now(),
            valueType: 'String'
        }]
    }));
    await page.route('**/api/sharedprefs/update', route => route.fulfill({ status: 500, json: { error: payload } }));

    await page.goto('/section/sharedpreferences');
    await expect(page.locator('#fileList')).toContainText(payload);
    await expect(page.locator('#prefsContainer .sp-pref-key')).toHaveText(payload);
    await expect(page.locator('#prefsContainer .sp-pref-value')).toHaveText(payload);
    await expect(page.locator('#recentChangesList')).toContainText(payload);
    expect(await page.locator('#prefsContainer img, #fileList img, #recentChangesList img').count()).toBe(0);
    expect(await page.locator('[onclick]').count()).toBe(0);
    await page.locator('.sp-pref-card').getByRole('button', { name: /Edit/ }).click();
    await page.locator('#saveBtn').click();
    await expect(page.locator('.sp-toast.error')).toContainText(payload);
    await expect(page.locator('.sp-toast img')).toHaveCount(0);
    expect(await page.evaluate(() => window.__prefsXss)).toBe(false);
});

test('SharedPreferences creates all supported types, edits, exports and deletes disposable Android keys', async ({ page, request }) => {
    const fileName = process.env.LENS_PREFS_TEST_FILE;
    test.skip(!process.env.LENS_URL || !fileName, 'Requires a disposable preference file name');
    expect(fileName).toMatch(/^lens_migration_e2e_[a-zA-Z0-9_]+$/);
    expect(await (await request.get('/api/sharedprefs/file/' + fileName)).json()).toEqual([]);
    const values = [
        ['String', 'migration_string', '{"message":"before"}', 'String'],
        ['Int', 'migration_int', '42', 'Int'],
        ['Long', 'migration_long', '1234567890123', 'Long'],
        ['Float', 'migration_float', '3.5', 'Float'],
        ['Boolean', 'migration_boolean', 'true', 'Boolean'],
        ['StringSet', 'migration_set', 'alpha,beta', 'StringSet']
    ];
    const card = key => page.locator('.sp-pref-card').filter({ has: page.locator('.sp-pref-key').getByText(key, { exact: true }) });
    try {
        await page.goto('/section/sharedpreferences');
        await expect(page.locator('#prefsContainer .sp-loading')).toHaveCount(0);
        for (const [type, key, value] of values) {
            await page.locator('#addKeyBtn').click();
            if (key === values[0][1]) {
                page.once('dialog', dialog => dialog.accept(fileName));
                await page.locator('#addKeyFile').selectOption('__new__');
            } else {
                await page.locator('#addKeyFile').selectOption(fileName);
            }
            await page.locator('#addKeyName').fill(key);
            await page.locator('#addKeyType').selectOption(type);
            if (type === 'Boolean') await page.locator('#addKeyBooleanValue').selectOption(value);
            else await page.locator('#addKeyValue').fill(value);
            const adding = page.waitForResponse('/api/sharedprefs/add');
            await page.locator('#addKeySubmitBtn').click();
            expect((await (await adding).json()).success).toBe(true);
            await expect(card(key)).toBeVisible();
        }
        const stored = await (await request.get('/api/sharedprefs/file/' + fileName)).json();
        expect(stored).toHaveLength(values.length);
        for (const [, key, value, type] of values) {
            const entry = stored.find(preference => preference.key === key);
            if (type === 'StringSet') {
                expect(entry.type).toBe(type);
                expect(entry.value).toContain('alpha');
                expect(entry.value).toContain('beta');
            } else {
                expect(entry.type).toBe(type);
                expect(entry.value).toBe(value);
            }
        }
        await page.locator('#fileList .sp-file-item').filter({ hasText: fileName }).click();
        const row = card('migration_string');
        await row.getByRole('button', { name: /Edit/ }).click();
        await page.locator('#modalTextarea').fill('{"message":"after"}');
        await page.locator('#saveBtn').click();
        await expect(row).toContainText('after');
        const change = page.locator('.sp-recent-item', { hasText: 'migration_string' }).filter({ hasText: 'Edited' }).first();
        await change.getByRole('button', { name: /View Diff/ }).click();
        await expect(page.locator('#diffOldValue')).toContainText('before');
        await expect(page.locator('#diffNewValue')).toContainText('after');
        page.once('dialog', dialog => dialog.accept());
        await page.locator('#restoreOldBtn').click();
        await expect(page.locator('#diffModal')).toBeHidden();
        await expect(row).toContainText('before');
        const downloading = page.waitForEvent('download');
        await page.locator('#exportBtn').click();
        const stream = await (await downloading).createReadStream();
        let content = '';
        for await (const chunk of stream) content += chunk;
        const exported = JSON.parse(content);
        expect(exported).toHaveLength(values.length);
        expect(exported.every(preference => preference.fileName === fileName)).toBe(true);
        for (const [, key] of values) {
            await card(key).getByRole('button', { name: '🗑️', exact: true }).click();
            await page.locator('#confirmDeleteBtn').click();
            await expect(card(key)).toHaveCount(0);
        }
    } finally {
        const remaining = await (await request.get('/api/sharedprefs/file/' + fileName)).json();
        for (const entry of remaining) {
            expect((await (await request.post('/api/sharedprefs/delete', { form: { fileName, key: entry.key } })).json()).success).toBe(true);
        }
        expect(await (await request.get('/api/sharedprefs/file/' + fileName)).json()).toEqual([]);
    }
});
