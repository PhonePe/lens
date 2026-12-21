export const databaseEnvelope = data => ({ success: true, data, errorCode: null, message: null });

export const databaseList = [
    { name: 'sandbox.db', size: 49152 },
    { name: 'analytics.db', size: 20480 }
];

export const databaseTables = {
    'sandbox.db': [{ name: 'contacts' }, { name: 'orders' }, { name: 'room_master_table' }],
    'analytics.db': [{ name: 'events' }]
};

export const databaseTableData = {
    contacts: {
        columns: ['id', 'name', 'email', 'meta'],
        rows: [
            { id: 1, name: 'Ada Lovelace', email: 'ada@example.com', meta: '{"vip":true}' },
            { id: 2, name: 'Grace Hopper', email: null, meta: null },
            { id: 3, name: 'Alan Turing', email: 'alan@example.com', meta: null }
        ],
        totalRows: 3
    },
    orders: {
        columns: ['order_id', 'contact_id', 'amount'],
        rows: [{ order_id: 101, contact_id: 1, amount: 499.5 }],
        totalRows: 1
    },
    room_master_table: { columns: ['id', 'identity_hash'], rows: [{ id: 42, identity_hash: 'a1b2c3' }], totalRows: 1 },
    events: { columns: ['id', 'name'], rows: [{ id: 1, name: 'app_open' }], totalRows: 1 }
};

export const databaseSchemas = {
    contacts: { primaryKeyColumns: [{ name: 'id' }], hasCompositeKey: false },
    orders: { primaryKeyColumns: [{ name: 'order_id' }], hasCompositeKey: false }
};

export const databaseRecentChanges = [
    {
        changeType: 'update',
        databaseName: 'sandbox.db',
        tableName: 'contacts',
        timestamp: Date.UTC(2024, 11, 6, 14, 30, 0),
        details: { name: 'Ada Lovelace', email: 'ada@example.com' },
        oldValues: { name: 'Ada', email: 'ada@example.com' }
    },
    {
        changeType: 'delete',
        databaseName: 'sandbox.db',
        tableName: 'orders',
        timestamp: Date.UTC(2024, 11, 6, 14, 0, 0),
        details: { order_id: 100, contact_id: 2, amount: 12 }
    }
];

export const databaseBatchHistory = [];

export function databaseResponse(pathname, params) {
    const tableName = params.get('tableName');
    switch (pathname) {
        case '/api/database/list': return databaseEnvelope(databaseList);
        case '/api/database/tables': return databaseEnvelope(databaseTables[params.get('dbName')] || []);
        case '/api/database/table/data': return databaseEnvelope(databaseTableData[tableName] || { columns: [], rows: [], totalRows: 0 });
        case '/api/database/table/schema': return databaseEnvelope(databaseSchemas[tableName] || { primaryKeyColumns: [] });
        case '/api/database/recent-changes': return databaseEnvelope(databaseRecentChanges);
        case '/api/database/batch/history': return databaseEnvelope(databaseBatchHistory);
        default: return undefined;
    }
}
