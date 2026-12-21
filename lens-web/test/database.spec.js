import { test, expect } from '@playwright/test';
import { databaseResponse, databaseRecentChanges } from './database-fixture.mjs';

async function mockDatabase(page, overrides = {}) {
    const posts = [];
    await page.route('**/api/database/**', async route => {
        const request = route.request();
        const url = new URL(request.url());
        if (request.method() === 'GET') {
            const json = databaseResponse(url.pathname, url.searchParams);
            return json ? route.fulfill({ json }) : route.fulfill({ status: 404, json: { success: false, data: null, errorCode: 'not_found', message: 'Not found' } });
        }
        posts.push({ path: url.pathname, body: request.postData() });
        const handler = overrides[url.pathname];
        return handler ? route.fulfill(handler(request)) : route.fulfill({ json: { success: true, data: { success: true }, errorCode: null, message: null } });
    });
    return posts;
}

const envelope = data => ({ json: { success: true, data, errorCode: null, message: null } });

test('Database bundle loads its layout and navigation', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.goto('/section/database');
    await expect(page).toHaveURL(/\/web\/database\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Database');
    await expect(page.locator('#databaseSelect')).toBeVisible();
    await expect(page.locator('#currentTableDisplay')).toHaveText('None');
    await expect(page.locator('#queryBody')).toBeHidden();
    await expect(page.locator('#batchBody')).toBeHidden();
    await expect(page.locator('#batchFileInput')).toBeHidden();
    await expect(page.locator('#dataContainer')).toContainText('Select a table to view data');
    for (const asset of ['css/inspector.css', 'css/layout.css', 'css/batch.css', 'js/database.js']) {
        expect((await request.get(`/web/database/${asset}`)).status()).toBe(200);
    }
    expect(errors).toEqual([]);
});

test('Database browses tables, rows and recent changes', async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const posts = await mockDatabase(page);
    await page.goto('/section/database');
    await expect(page.locator('#totalDatabases')).toHaveText('2');
    await expect(page.locator('#databaseSelect option')).toHaveText(['Select database...', 'sandbox.db (48.0 KB)', 'analytics.db (20.0 KB)']);
    await expect(page.locator('#recentChangesList .rc-item')).toHaveCount(databaseRecentChanges.length);
    await expect(page.locator('#recentChangesList .rc-item').first()).toContainText('UPDATE');

    await page.locator('#databaseSelect').selectOption('sandbox.db');
    await expect(page.locator('#totalTables')).toHaveText('3');
    await expect(page.locator('#tablesList .table-item')).toHaveCount(3);
    await page.locator('#tableSearch').fill('ord');
    await expect(page.locator('#tablesList .table-item')).toHaveText(['📊orders']);
    await page.locator('#tableSearch').fill('');
    await expect(page.locator('#tablesList .table-item')).toHaveCount(3);

    await page.locator('.table-item', { hasText: 'contacts' }).click();
    await expect(page.locator('.table-item.active')).toContainText('contacts');
    await expect(page.locator('#currentTableDisplay')).toHaveText('contacts');
    await expect(page.locator('#dataContainer .toolbar')).toContainText('3 total rows');
    await expect(page.locator('#dataContainer tbody tr')).toHaveCount(3);
    await expect(page.locator('#dataContainer')).toContainText('Grace Hopper');
    await page.locator('#tableSearchInput').fill('turing');
    await expect(page.locator('#dataContainer tbody tr')).toHaveCount(1);
    await expect(page.locator('#dataContainer tbody')).toContainText('Alan Turing');

    await page.locator('#recentChangesList .rc-item').first().click();
    await expect(page.locator('.modal-content')).toContainText('contacts');
    await expect(page.locator('.modal-content')).toContainText('Ada Lovelace');
    await page.locator('.modal-close').click();
    await expect(page.locator('.modal-overlay')).toHaveCount(0);

    page.once('dialog', dialog => dialog.accept());
    await page.locator('#clearRecentChangesBtn').click();
    await expect(page.locator('#recentChangesList')).toContainText('No changes yet');
    expect(posts.map(post => post.path)).toEqual(['/api/database/recent-changes/clear']);
    expect(errors).toEqual([]);
});

test('Database runs console queries and reports query errors', async ({ page }) => {
    await mockDatabase(page, {
        '/api/database/query': request => new URLSearchParams(request.postData()).get('query').includes('missing')
            ? { status: 400, json: { success: false, data: null, errorCode: 'query_failed', message: 'no such table: missing' } }
            : envelope({ columns: ['total'], rows: [{ total: 3 }], totalRows: 1 })
    });
    await page.goto('/section/database');
    await page.locator('#databaseSelect').selectOption('sandbox.db');
    await page.locator('.table-item', { hasText: 'contacts' }).click();
    await expect(page.locator('#dataContainer tbody tr')).toHaveCount(3);

    await page.locator('#queryHeader').click();
    await expect(page.locator('#queryBody')).toBeVisible();
    await expect(page.locator('#queryToggle')).toHaveText('▲');
    await page.getByRole('button', { name: 'COUNT' }).click();
    await expect(page.locator('#queryInput')).toHaveValue('SELECT COUNT(*) FROM contacts');
    const request = page.waitForRequest('**/api/database/query');
    await page.getByRole('button', { name: '▶️ Execute' }).click();
    expect(Object.fromEntries(new URLSearchParams((await request).postData()))).toEqual({ dbName: 'sandbox.db', query: 'SELECT COUNT(*) FROM contacts' });
    await expect(page.locator('.toast.success')).toHaveText('Query executed successfully');
    await expect(page.locator('#currentTableDisplay')).toHaveText('Query Result');
    await expect(page.locator('#dataContainer tbody tr')).toHaveText([/3/]);

    await page.locator('#queryInput').fill('SELECT * FROM missing');
    await page.getByRole('button', { name: '▶️ Execute' }).click();
    await expect(page.locator('#dataContainer')).toContainText('Query Error');
    await expect(page.locator('#dataContainer')).toContainText('no such table: missing');
    await page.getByRole('button', { name: 'Clear', exact: true }).first().click();
    await expect(page.locator('#queryInput')).toHaveValue('');
    await page.locator('#queryHeader').click();
    await expect(page.locator('#queryBody')).toBeHidden();
    await expect(page.locator('#queryToggle')).toHaveText('▼');
});

test('Database batch executor loads files, confirms writes and renders results', async ({ page }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const queries = [
        { db: 'sandbox.db', query: "UPDATE contacts SET name = 'Ada' WHERE id = 1" },
        { db: 'analytics.db', query: 'SELECT * FROM events' }
    ];
    await mockDatabase(page, {
        '/api/database/batch/execute': () => envelope({
            success: true, totalQueries: 2, successfulQueries: 2, failedQueries: 0, executionTimeMs: 9,
            queryResults: [
                { success: true, rowsAffected: 1, executionTimeMs: 4 },
                { success: true, resultRows: [{ id: 1, name: 'app_open' }], executionTimeMs: 5 }
            ]
        })
    });
    await page.goto('/section/database');
    await page.locator('#batchHeader').click();
    await expect(page.locator('#batchBody')).toBeVisible();
    await expect(page.locator('#batchToggle')).toHaveText('▲');

    await page.getByRole('button', { name: 'Load Example' }).click();
    expect(JSON.parse(await page.locator('#batchQueryInput').inputValue())).toHaveLength(3);
    await page.getByRole('button', { name: 'Clear', exact: true }).last().click();
    await expect(page.locator('#batchQueryInput')).toHaveValue('');

    await page.locator('#batchFileInput').setInputFiles({ name: 'notes.txt', mimeType: 'text/plain', buffer: Buffer.from('[]') });
    await expect(page.locator('.toast.error')).toHaveText('Error: Please upload a .json file');
    const chooser = page.waitForEvent('filechooser');
    await page.locator('#batchDropZone').click();
    await (await chooser).setFiles({ name: 'batch.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(queries)) });
    await expect(page.locator('.toast.success')).toHaveText('Loaded batch.json with 2 queries');
    expect(JSON.parse(await page.locator('#batchQueryInput').inputValue())).toEqual(queries);

    const dialogs = [];
    page.on('dialog', dialog => { dialogs.push(dialog.message()); dialog.accept(); });
    const request = page.waitForRequest('**/api/database/batch/execute');
    await page.locator('#executeBatchBtn').click();
    const body = (await request).postDataJSON();
    expect(body.confirmWrites).toBe(true);
    expect(body.queries).toEqual(queries);
    expect(dialogs).toEqual([expect.stringContaining('can modify')]);
    await expect(page.locator('#batchResults .result-row')).toHaveCount(2);
    await expect(page.locator('#batchResults')).toContainText('2 Succeeded');
    await expect(page.locator('#batchResults .result-row').first()).toContainText('1 rows affected');
    await expect(page.locator('#batchResults .result-row').last()).toContainText('1 rows returned');

    await page.getByRole('button', { name: '📜 History' }).click();
    await expect(page.locator('.modal-content')).toContainText('No batch history yet');
    expect(errors).toEqual([]);
});


async function removeFixtureRow(request, dbName, id) {
    const response = await request.post('/api/database/write-query', {
        form: {
            dbName,
            query: `DELETE FROM contacts WHERE id = ${id}`,
            confirmWrite: 'true'
        }
    });
    expect(response.status(), 'Could not clean up the database test row').toBe(200);
}

test.describe('Android SQLite browser', () => {
    test.skip(!process.env.LENS_URL, 'Requires the Android integration server');

    test('uses the response envelope and rejects database paths and unconfirmed SQL', async ({ page, request }) => {
        const listResponse = await request.get('/api/database/list');
        expect(listResponse.status()).toBe(200);
        const list = await listResponse.json();
        expect(list).toMatchObject({ success: true, errorCode: null, message: null });
        expect(Array.isArray(list.data)).toBe(true);
        for (const database of list.data) {
            expect(database).toHaveProperty('name');
            expect(database).not.toHaveProperty('path');
        }

        const traversal = await request.get('/api/database/tables', { params: { dbName: '../databases-other/other.db' } });
        expect(traversal.status()).toBe(400);
        expect(await traversal.json()).toMatchObject({
            success: false,
            data: null,
            errorCode: 'invalid_database'
        });
        const legacyPath = await request.get('/api/database/tables', { params: { dbPath: '/etc/passwd' } });
        expect(legacyPath.status()).toBe(400);
        expect((await legacyPath.json()).success).toBe(false);

        if (list.data.length) {
            const dbName = list.data[0].name;
            const missingRowId = await request.post('/api/database/delete-row', {
                data: { dbName, tableName: 'lens_probe' }
            });
            expect(missingRowId.status()).toBe(400);
            expect(await missingRowId.json()).toMatchObject({
                success: false,
                data: null,
                errorCode: 'invalid_request',
                message: 'rowId is required'
            });

            const malformedRowRequest = await request.post('/api/database/insert-row', {
                data: '{'
            });
            expect(malformedRowRequest.status()).toBe(400);
            expect(await malformedRowRequest.json()).toMatchObject({
                success: false,
                data: null,
                errorCode: 'invalid_request'
            });

            const read = await request.post('/api/database/query', {
                form: { dbName, query: 'SELECT 1 AS lens_probe' }
            });
            expect(read.status()).toBe(200);
            expect((await read.json()).data.rows[0].lens_probe).toBe(1);

            const writeThroughReadRoute = await request.post('/api/database/query', {
                form: { dbName, query: 'DELETE FROM nothing' }
            });
            expect(writeThroughReadRoute.status()).toBe(400);
            expect((await writeThroughReadRoute.json()).success).toBe(false);

            const write = await request.post('/api/database/write-query', {
                form: { dbName, query: 'DELETE FROM nothing', confirmWrite: 'false' }
            });
            expect(write.status()).toBe(409);
            expect((await write.json()).message).toContain('confirmWrite=true');

            const batch = await request.post('/api/database/batch/execute', {
                data: {
                    batchId: 'lens-unconfirmed-write-test',
                    timestamp: Date.now(),
                    confirmWrites: false,
                    queries: [{ db: dbName, query: 'DELETE FROM nothing' }]
                }
            });
            expect(batch.status()).toBe(409);
            expect((await batch.json()).message).toContain('confirmWrites=true');
        }

        await page.goto('/section/database');
        await expect(page.locator('#databaseSelect')).toBeVisible();
        if (list.data.length) {
            await page.locator('#databaseSelect').selectOption(list.data[0].name);
            await expect(page.locator('#tablesList')).not.toContainText('Loading...');
            const firstTable = page.locator('.table-item').first();
            if (await firstTable.count()) {
                await firstTable.click();
                await expect(page.locator('#dataContainer')).not.toContainText('Loading data...');
            }
        }
    });

    test('inserts, edits and deletes a row through the database UI', async ({ page, request }) => {
        const dbName = process.env.LENS_TEST_DB;
        test.skip(!dbName, 'Requires a disposable SQLite database fixture');
        const id = Date.now();
        const name = `Lens UI ${id}`;
        try {
            await page.goto('/section/database');
            await expect(page.locator('#databaseSelect option', { hasText: dbName })).toHaveCount(1);
            await page.locator('#databaseSelect').selectOption(dbName);
            await page.locator('.table-item', { hasText: 'contacts' }).click();
            await expect(page.locator('#dataContainer')).toContainText('Seed');

            await page.getByRole('button', { name: /Insert Row/ }).click();
            await page.locator('#insert_id').fill(String(id));
            await page.locator('#insert_name').fill(name);
            await page.locator('.modal-footer button.primary').click();
            await expect(page.locator('#dataContainer')).toContainText(name);

            await page.locator('#dataContainer tr', { hasText: name }).locator('button.edit').click();
            await page.locator('#edit_name').fill(`${name} Edited`);
            await page.locator('.modal-footer button.primary').click();
            await expect(page.locator('#dataContainer')).toContainText(`${name} Edited`);

            await page.locator('#dataContainer tr', { hasText: `${name} Edited` }).locator('button.delete').click();
            await page.locator('.modal-footer button.delete').click();
            await expect(page.locator('#dataContainer')).not.toContainText(`${name} Edited`);
            await expect(page.locator('#dataContainer')).toContainText('Seed');
        } finally {
            await removeFixtureRow(request, dbName, id);
        }
    });

    test('enforces confirmation for real SQL writes and executes a confirmed batch', async ({ page, request }) => {
        const dbName = process.env.LENS_TEST_DB;
        test.skip(!dbName, 'Requires a disposable SQLite database fixture');
        const id = Date.now();
        const write = { dbName, query: `INSERT INTO contacts VALUES (${id}, 'Raw', NULL)` };
        try {
            const rejected = await request.post('/api/database/write-query', { form: write });
            expect(rejected.status()).toBe(409);
            expect((await rejected.json()).success).toBe(false);
            const allowed = await request.post('/api/database/write-query', {
                form: { ...write, confirmWrite: 'true' }
            });
            expect(allowed.status()).toBe(200);
            expect((await allowed.json()).success).toBe(true);

            const batch = [
                { db: dbName, query: `UPDATE contacts SET name = 'Batch' WHERE id = ${id}` },
                { db: dbName, query: `SELECT id, name FROM contacts WHERE id = ${id}` }
            ];
            const rejectedBatch = await request.post('/api/database/batch/execute', {
                data: { batchId: `lens-unconfirmed-${id}`, timestamp: Date.now(), queries: batch }
            });
            expect(rejectedBatch.status()).toBe(409);
            expect((await rejectedBatch.json()).success).toBe(false);

            await page.goto('/section/database');
            await page.locator('#batchHeader').click();
            await page.locator('#batchQueryInput').fill(JSON.stringify(batch));
            page.once('dialog', dialog => dialog.accept());
            const execution = page.waitForResponse(response =>
                response.url().endsWith('/api/database/batch/execute') && response.request().method() === 'POST'
            );
            await page.locator('#executeBatchBtn').click();
            const response = await execution;
            expect(response.status()).toBe(200);
            const result = await response.json();
            expect(result.success).toBe(true);
            expect(result.data.success).toBe(true);
            expect(result.data.successfulQueries).toBe(2);
            await expect(page.locator('#batchResults')).toContainText('Batch');

            const verify = await request.post('/api/database/query', {
                form: { dbName, query: `SELECT id, name FROM contacts WHERE id = ${id}` }
            });
            expect(verify.status()).toBe(200);
            expect((await verify.json()).data.rows).toContainEqual({ id, name: 'Batch' });
        } finally {
            await removeFixtureRow(request, dbName, id);
        }
    });
});
