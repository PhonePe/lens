export const stateTree = {
    success: true,
    summary: { activities: 1, fragments: 0, viewModels: 0, singletons: 1, fields: 2 },
    application: {
        id: 'app', name: 'ExampleApplication', className: 'example.ExampleApplication', type: 'Application',
        fields: [{ name: 'sampleCount', type: 'Int', value: '5', fieldPath: 'app.sampleCount', isEditable: true }]
    },
    singletons: [{ id: 'singleton', name: 'SampleStore', className: 'example.SampleStore', type: 'object', lazy: true, fieldCount: 1 }],
    components: [{ id: 'screen', name: 'MainActivity', type: 'Activity', lifecycleState: 'RESUMED', fields: [] }]
};

export const expandedState = {
    success: true, path: 'singleton',
    fields: [{ name: 'label', type: 'String', value: 'Preview state', fieldPath: 'singleton.label', isEditable: true }]
};

export const stateHistory = {
    success: true,
    history: [{ time: '12:00:00', viewModel: 'SampleViewModel', field: 'count', type: 'Int', oldValue: '4', newValue: '5' }]
};

export const stateCode = { success: true, skeleton: 'class ExampleApplication {\n    var sampleCount: Int = 5\n}' };
