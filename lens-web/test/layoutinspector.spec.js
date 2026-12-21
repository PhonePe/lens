import { test, expect } from '@playwright/test';
import { layoutSnapshot, layoutCapture } from './layoutinspector-fixture.mjs';

test('Layout Inspector loads hierarchy and capture, guide, preview modes and accessibility', async ({ page, request }) => {
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    const snapshot = await (await request.get('/api/layoutinspector/snapshot')).json();
    expect(snapshot.roots.length).toBeGreaterThan(0);
    await page.goto('/section/layoutinspector');
    await expect(page).toHaveURL(/\/web\/layoutinspector\/index\.html$/);
    await expect(page.locator('.sidebar-tile.active')).toContainText('Layout Inspector');
    await expect(page.locator('.li-status')).toHaveClass(/ready/);
    await expect(page.locator('#treeContent .li-node-row').first()).toBeVisible();
    expect(await page.locator('#screenImage').evaluate(image => image.complete && image.naturalWidth > 0)).toBe(true);
    for (const asset of ['css/layoutinspector.css', 'js/layoutinspector.js']) {
        expect((await request.get(`/web/layoutinspector/${asset}`)).status()).toBe(200);
    }
    await page.locator('#howItWorksButton').click();
    await expect(page.getByRole('dialog')).toContainText('The three panels');
    await page.keyboard.press('Escape');
    await expect(page.getByRole('dialog')).toBeHidden();
    await page.locator('#treeContent .li-node-row').first().click();
    await expect(page.locator('#sideContent')).toContainText('Overview');
    await page.locator('[data-tab="accessibility"]').click();
    await expect(page.locator('#sideContent')).toContainText('TalkBack');
    await page.locator('#a11yOverlayToggle').check();
    await page.locator('#focusOrderToggle').check();
    await page.locator('#visionSelect').selectOption('protanopia');
    await expect(page.locator('#screenImage')).toHaveCSS('filter', /li-vision-protanopia/);
    await page.locator('#threeDToggle').check();
    await expect(page.locator('#threeDStage')).toBeVisible();
    await expect(page.locator('#threeDStage .li-3d-layer').first()).toBeVisible();
    await page.locator('#layerSpacing').fill('45');
    await page.locator('#reset3DButton').click();
    await page.locator('#threeDToggle').uncheck();
    await expect(page.locator('#deviceFrame')).toBeVisible();
    await page.locator('#visionSelect').selectOption('none');
    await page.locator('#viewOptionsButton').click();
    await page.locator('#frameworkToggle').check();
    await page.locator('#unmergedToggle').check();
    await page.keyboard.press('Escape');
    await page.locator('#editableToggle').check();
    const refreshed = page.waitForResponse(/\/api\/layoutinspector\/snapshot/);
    await page.locator('#refreshButton').click();
    expect((await refreshed).ok()).toBe(true);
    expect(errors).toEqual([]);
});

test('Layout Inspector searches, applies edits, undoes, redoes and resets', async ({ page }) => {
    const snapshot = structuredClone(layoutSnapshot);
    const title = snapshot.roots[0].children[0];
    await page.route('**/api/layoutinspector/snapshot?*', route => route.fulfill({ json: snapshot }));
    await page.route('**/api/layoutinspector/capture?*', route => route.fulfill({ contentType: 'image/svg+xml', body: layoutCapture }));
    await page.route('**/api/layoutinspector/edit', route => {
        const body = route.request().postDataJSON();
        expect(body.composeEditKey).toBe('preview-title');
        title.parameters[0].value = body.values.text;
        title.parameters[0].edited = true;
        title.properties.text = body.values.text;
        title.id = 'c:edited-preview-title';
        return route.fulfill({ json: { success: true, message: 'Updated', activeEdits: 1 } });
    });
    await page.route('**/api/layoutinspector/reset', route => {
        title.parameters[0].value = 'Preview heading';
        title.parameters[0].edited = false;
        title.properties.text = 'Preview heading';
        title.id = 'c:preview-title';
        return route.fulfill({ json: { success: true, message: 'Reset', activeEdits: 0 } });
    });
    await page.goto('/section/layoutinspector');
    await expect(page.locator('.li-status')).toHaveClass(/ready/);
    await page.locator('#treeSearch').fill('Preview heading');
    await page.locator('.li-node-row', { hasText: 'Preview heading' }).click();
    const input = page.locator('[data-live-property="text"]');
    await input.fill('Updated preview');
    await page.locator('[data-edit="apply"]').click();
    await expect(input).toHaveValue('Updated preview');
    await expect(page.locator('#undoButton')).toBeEnabled();
    await page.locator('#undoButton').click();
    await expect(input).toHaveValue('Preview heading');
    await page.locator('#redoButton').click();
    await expect(input).toHaveValue('Updated preview');
    await page.locator('[data-edit="reset"]').click();
    await expect(input).toHaveValue('Preview heading');
    await expect(page.locator('#undoButton')).toBeDisabled();
});

test('Layout Inspector surfaces snapshot, capture and edit failures', async ({ page }) => {
    await page.route('**/api/layoutinspector/snapshot?*', route => route.fulfill({ status: 503, json: { error: 'No foreground Activity is available' } }));
    await page.goto('/section/layoutinspector');
    await expect(page.locator('#statusText')).toHaveText('No foreground Activity is available');
    await page.unroute('**/api/layoutinspector/snapshot?*');
    await page.route('**/api/layoutinspector/snapshot?*', route => route.fulfill({ status: 503, body: 'not JSON' }));
    await page.locator('#refreshButton').click();
    await expect(page.locator('#statusText')).toHaveText('Request failed (503)');
    await page.unroute('**/api/layoutinspector/snapshot?*');
    await page.route('**/api/layoutinspector/snapshot?*', route => route.fulfill({ json: layoutSnapshot }));
    await page.route('**/api/layoutinspector/capture?*', route => route.fulfill({ status: 503, body: 'Capture unavailable' }));
    await page.locator('#refreshButton').click();
    await expect(page.locator('#statusText')).toContainText('screen capture failed');
    await page.route('**/api/layoutinspector/capture?*', route => route.fulfill({ contentType: 'image/svg+xml', body: layoutCapture }));
    await page.locator('#refreshButton').click();
    await expect(page.locator('.li-status')).toHaveClass(/ready/);
    await page.locator('.li-node-row', { hasText: 'Preview heading' }).click();
    await page.locator('[data-live-property="text"]').fill('Rejected');
    await page.route('**/api/layoutinspector/edit', route => route.fulfill({ status: 404, json: { success: false, message: 'Element no longer available' } }));
    await page.locator('[data-edit="apply"]').click();
    await expect(page.locator('#liveEditFeedback.error')).toHaveText('Element no longer available');
});

test('Layout Inspector omits a parent pixel canvas when its bounds contain a child', async ({ page }) => {
    await page.route('**/api/layoutinspector/snapshot?*', route => route.fulfill({ json: layoutSnapshot }));
    await page.route('**/api/layoutinspector/capture?*', route => route.fulfill({ contentType: 'image/svg+xml', body: layoutCapture }));
    await page.goto('/section/layoutinspector');
    await expect(page.locator('.li-status')).toHaveClass(/ready/);
    await page.locator('#threeDToggle').check();

    await expect(page.locator('#threeDScene .li-3d-layer[data-id="c:preview-screen"] canvas')).toHaveCount(0);
    await expect(page.locator('#threeDScene .li-3d-layer[data-id="c:preview-title"] canvas')).toHaveCount(1);
});

test('Layout Inspector edits the sample heading on Android and restores it with undo/reset', async ({ page, request }) => {
    const text = process.env.LENS_LAYOUT_TEST_TEXT;
    test.skip(!process.env.LENS_URL || !text, 'Requires an explicitly selected disposable sample heading');
    const snapshot = await (await request.get('/api/layoutinspector/snapshot')).json();
    const matches = [];
    function visit(node) {
        if (node.composeEditKey &&
            node.parameters?.some(parameter => parameter.name === 'text' && parameter.value === text && parameter.editType === 'string')) matches.push(node);
        node.children?.forEach(visit);
    }
    snapshot.roots.forEach(visit);
    expect(matches).toHaveLength(1);
    const node = matches[0];
    let mayHaveEdit = false;
    try {
        await page.goto('/section/layoutinspector');
        await expect(page.locator('.li-status')).toHaveClass(/ready/);
        await page.locator('#treeSearch').fill(text);
        await page.locator('.li-node-row').filter({ hasText: text }).last().click();
        const input = page.locator('[data-live-property="text"]');
        await expect(input).toHaveValue(text);
        await input.fill('LENS MIGRATION TEST');
        const editing = page.waitForResponse('/api/layoutinspector/edit');
        mayHaveEdit = true;
        await page.locator('[data-edit="apply"]').click();
        expect((await (await editing).json()).success).toBe(true);
        await expect(page.locator('#statusText')).toContainText('Updated the running composition');
        await expect(input).toHaveValue('LENS MIGRATION TEST');
        await page.locator('#undoButton').click();
        await expect(page.locator('#statusText')).toHaveText('0 edits applied');
        await expect(input).toHaveValue(text);
        await page.locator('#redoButton').click();
        await expect(page.locator('#statusText')).toHaveText('1 edit applied');
        await expect(input).toHaveValue('LENS MIGRATION TEST');
        await page.locator('[data-edit="reset"]').click();
        await expect(page.locator('#statusText')).toContainText('Reset the selected node');
        await expect(input).toHaveValue(text);
        mayHaveEdit = false;
    } finally {
        if (mayHaveEdit) {
            const restored = await request.post('/api/layoutinspector/reset', { data: { nodeId: node.id, composeEditKey: node.composeEditKey } });
            const result = await restored.json();
            if (!result.success) expect(result.message).toBe('The selected node has no active live edits');
        }
    }
});
