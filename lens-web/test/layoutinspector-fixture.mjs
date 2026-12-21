const bounds = { left: 24, top: 80, right: 296, bottom: 124 };
const title = {
    id: 'c:preview-title', type: 'compose', name: 'Text', className: 'Text',
    bounds, source: { file: 'PreviewScreen.kt', line: 12, offset: 0 },
    composeEditKey: 'preview-title', properties: { text: 'Preview heading' },
    parameters: [{ name: 'text', value: 'Preview heading', editType: 'string', edited: false }],
    modifiers: [], actions: [], issues: [], children: []
};
const semantics = {
    id: 's:preview-button', type: 'semantics', name: 'Button', className: 'Button',
    bounds: { left: 24, top: 160, right: 64, bottom: 192 },
    properties: { role: 'Button' }, parameters: [], modifiers: [], actions: ['OnClick'],
    issues: [{ severity: 'warning', message: 'Missing accessibility label' }], children: []
};

export const layoutSnapshot = {
    activity: 'example.lens.PreviewActivity', width: 320, height: 640, density: 1,
    capturedAt: 1700000000000, composeStatus: 'Compose tooling active',
    roots: [{
        id: 'c:preview-screen', type: 'compose', name: 'PreviewScreen', className: 'PreviewScreen',
        bounds: { left: 0, top: 0, right: 320, bottom: 640 },
        properties: {}, parameters: [], modifiers: [], actions: [], issues: [], children: [title]
    }],
    semanticsMergedRoots: [semantics], semanticsUnmergedRoots: [semantics]
};

export const layoutCapture = '<svg xmlns="http://www.w3.org/2000/svg" width="320" height="640"><rect width="320" height="640" fill="#202020"/><text x="24" y="110" fill="#e0e0e0" font-size="24">Preview heading</text><rect x="24" y="160" width="40" height="32" fill="#4CAF50"/></svg>';
