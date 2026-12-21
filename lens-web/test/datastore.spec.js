import { test, expect } from '@playwright/test';
import { dataStoreList, dataStoreChanges } from './datastore-fixture.mjs';

test('DataStore bundle loads files, recent changes and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const data = await (await request.get('/api/datastore/list')).json();
    const changes = await (await request.get('/api/datastore/recent-changes')).json();
    await page.goto('/section/datastore');
    await expect(page).toHaveURL(/\/web\/datastore\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('DataStore');
    await expect(page.locator('#totalFiles')).toHaveText(String(data.files.length));
    await expect(page.locator('#totalKeys')).toHaveText(String(data.allData.length));
    await expect(page.locator('#totalChanges')).toHaveText(String(changes.length));
    await expect(page.locator('#fileList .ds-file-item')).toHaveCount(data.files.length);
    for (const asset of ['css/layout.css', 'css/sidebar.css', 'css/content.css', 'css/modals.css', 'js/datastore.js']) {
        expect((await request.get(`/web/datastore/${asset}`)).status()).toBe(200);
    }
    await expect(page.locator('#addModal')).toBeHidden();
    expect(errors).toEqual([]);
});

test('DataStore selects, searches, edits, adds, deletes and clears entries', async ({ page }) => {
    const data = structuredClone(dataStoreList);
    let changes = structuredClone(dataStoreChanges);
    const writes = [];
    await page.route('**/api/datastore/list', route => route.fulfill({ json: data }));
    await page.route('**/api/datastore/recent-changes', route => route.fulfill({ json: changes }));
    await page.route('**/api/datastore/update', route => {
        const body = route.request().postDataJSON();
        writes.push(['update', body]);
        data.allData.find(entry => entry.fileName === body.fileName && entry.key === body.key).value = body.value;
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/datastore/add', route => {
        const body = route.request().postDataJSON();
        writes.push(['add', body]);
        data.allData.push({ fileName: body.fileName, key: body.key, value: body.value, type: 'Long' });
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/datastore/delete', route => {
        const body = route.request().postDataJSON();
        writes.push(['delete', body]);
        data.allData = data.allData.filter(entry => !(entry.fileName === body.fileName && entry.key === body.key));
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/datastore/clear-all', route => {
        const body = route.request().postDataJSON();
        writes.push(['clear-all', body]);
        data.allData = data.allData.filter(entry => entry.fileName !== body.fileName);
        return route.fulfill({ json: { success: true } });
    });
    await page.route('**/api/datastore/clear-changes', route => {
        changes = [];
        return route.fulfill({ json: { success: true } });
    });
    page.on('dialog', dialog => dialog.accept());

    await page.goto('/section/datastore');
    await expect(page.locator('#recentChanges')).toContainText('theme');
    await page.locator('#fileList .ds-file-item').filter({ hasText: 'preview_session' }).click();
    await expect(page.locator('#tableContainer')).toContainText('This DataStore file is empty');
    await page.locator('#fileList .ds-file-item').filter({ hasText: 'preview_settings' }).click();
    await expect(page.locator('#tableTitle')).toHaveText('preview_settings');
    await expect(page.locator('#tableActions')).toBeVisible();
    await expect(page.locator('.ds-table tbody tr')).toHaveCount(3);

    await page.locator('#searchKey').fill('theme');
    await expect(page.locator('.ds-table tbody tr')).toHaveCount(1);
    await page.locator('#searchKey').fill('');
    await page.locator('#searchValue').fill('nothing-matches');
    await expect(page.locator('#tableContainer')).toContainText('No entries match your search');
    await page.locator('#searchValue').fill('');

    const theme = page.locator('.ds-table tbody tr', { hasText: 'theme' });
    await theme.getByRole('button', { name: /Edit/ }).click();
    await theme.locator('textarea').fill('light');
    await theme.getByRole('button', { name: /Save/ }).click();
    await expect(page.locator('.ds-toast.success')).toContainText('Entry updated');
    await expect(page.locator('.ds-table tbody tr', { hasText: 'theme' }).locator('.ds-value-display')).toHaveText('light');

    await page.locator('#addKeyBtn').click();
    await expect(page.locator('#addModal')).toBeVisible();
    await expect(page.locator('#addFileName')).toHaveValue('preview_settings');
    await page.getByRole('button', { name: 'Add Entry', exact: true }).click();
    await expect(page.locator('.ds-toast.error').last()).toContainText('Key is required');
    await page.locator('#addKey').fill('last_sync');
    await page.locator('#addType').selectOption('Long');
    await page.locator('#addValue').fill('1700000000000');
    await page.getByRole('button', { name: 'Add Entry', exact: true }).click();
    await expect(page.locator('#addModal')).toBeHidden();
    await expect(page.locator('.ds-table tbody tr', { hasText: 'last_sync' })).toContainText('1700000000000');

    await page.locator('.ds-table tbody tr', { hasText: 'onboarded' }).getByRole('button', { name: '🗑️' }).click();
    await expect(page.locator('.ds-table tbody tr', { hasText: 'onboarded' })).toHaveCount(0);
    await page.locator('#clearFileBtn').click();
    await expect(page.locator('#tableContainer')).toContainText('This DataStore file is empty');
    await page.locator('#clearRecentBtn').click();
    await expect(page.locator('#recentChanges')).toContainText('No recent changes');

    expect(writes).toEqual([
        ['update', { fileName: 'preview_settings', key: 'theme', value: 'light', type: 'String' }],
        ['add', { fileName: 'preview_settings', key: 'last_sync', value: '1700000000000', type: 'Long' }],
        ['delete', { fileName: 'preview_settings', key: 'onboarded', type: 'Boolean' }],
        ['clear-all', { fileName: 'preview_settings' }]
    ]);
});

test('DataStore surfaces API failures', async ({ page }) => {
    await page.route('**/api/datastore/list', route => route.fulfill({ json: dataStoreList }));
    await page.route('**/api/datastore/recent-changes', route => route.fulfill({ json: [] }));
    await page.route('**/api/datastore/update', route => route.fulfill({ json: { success: false, error: 'Value is not a valid Integer' } }));
    await page.goto('/section/datastore');
    await page.locator('#fileList .ds-file-item').filter({ hasText: 'preview_settings' }).click();
    const row = page.locator('.ds-table tbody tr', { hasText: 'launch_count' });
    await row.getByRole('button', { name: /Edit/ }).click();
    await row.locator('textarea').fill('seven');
    await row.getByRole('button', { name: /Save/ }).click();
    await expect(page.locator('.ds-toast.error')).toContainText('Value is not a valid Integer');
    await page.unroute('**/api/datastore/list');
    await page.route('**/api/datastore/list', route => route.fulfill({ status: 500, body: 'not json' }));
    await page.locator('#refreshBtn').click();
    await expect(page.locator('.ds-toast.error').last()).toContainText('Error loading DataStore data');
});

test('DataStore adds every type, edits, deletes and clears a disposable Android file', async ({ page, request }) => {
    const fileName = process.env.LENS_DATASTORE_TEST_FILE;
    test.skip(!process.env.LENS_URL || !fileName, 'Requires an empty disposable DataStore file');
    expect(fileName).toMatch(/^lens_migration_e2e_[a-zA-Z0-9_]+$/);
    const entriesOf = async () => (await (await request.get('/api/datastore/list')).json()).allData
        .filter(entry => entry.fileName === fileName);
    expect(await entriesOf()).toEqual([]);
    const values = [
        ['String', 'migration_string', 'before', 'String'],
        ['Boolean', 'migration_boolean', 'true', 'Boolean'],
        ['Int', 'migration_int', '42', 'Integer'],
        ['Long', 'migration_long', '1234567890123', 'Long'],
        ['Float', 'migration_float', '3.5', 'Float'],
        ['Double', 'migration_double', '2.25', 'Double']
    ];
    page.on('dialog', dialog => dialog.accept());
    try {
        await page.goto('/section/datastore');
        await page.locator('#fileList .ds-file-item').filter({ hasText: fileName }).click();
        for (const [type, key, value] of values) {
            await page.locator('#addKeyBtn').click();
            await page.locator('#addFileName').selectOption(fileName);
            await page.locator('#addKey').fill(key);
            await page.locator('#addType').selectOption(type);
            await page.locator('#addValue').fill(value);
            const adding = page.waitForResponse('/api/datastore/add');
            await page.getByRole('button', { name: 'Add Entry', exact: true }).click();
            expect((await (await adding).json()).success).toBe(true);
            await expect(page.locator('.ds-table tbody tr', { hasText: key })).toBeVisible();
        }
        const stored = await entriesOf();
        expect(stored).toHaveLength(values.length);
        for (const [, key, value, type] of values) {
            expect(stored.find(entry => entry.key === key)).toMatchObject({ value, type });
        }

        const row = page.locator('.ds-table tbody tr', { hasText: 'migration_string' });
        await row.getByRole('button', { name: /Edit/ }).click();
        await row.locator('textarea').fill('after');
        const updating = page.waitForResponse('/api/datastore/update');
        await row.getByRole('button', { name: /Save/ }).click();
        expect((await (await updating).json()).success).toBe(true);
        await expect(page.locator('.ds-table tbody tr', { hasText: 'migration_string' }).locator('.ds-value-display')).toHaveText('after');
        await expect(page.locator('#recentChanges')).toContainText('migration_string');

        const deleting = page.waitForResponse('/api/datastore/delete');
        await page.locator('.ds-table tbody tr', { hasText: 'migration_boolean' }).getByRole('button', { name: '🗑️' }).click();
        expect((await (await deleting).json()).success).toBe(true);
        await expect(page.locator('.ds-table tbody tr', { hasText: 'migration_boolean' })).toHaveCount(0);

        const clearing = page.waitForResponse('/api/datastore/clear-all');
        await page.locator('#clearFileBtn').click();
        expect((await (await clearing).json()).success).toBe(true);
        await expect(page.locator('#tableContainer')).toContainText('This DataStore file is empty');
    } finally {
        await request.post('/api/datastore/clear-all', { data: { fileName } });
        expect(await entriesOf()).toEqual([]);
    }
});
