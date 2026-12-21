package com.phonepe.appandroid.lens.feature.database.routes

import android.content.Context
import com.phonepe.appandroid.lens.feature.database.service.DatabaseService
import io.ktor.http.HttpStatusCode
import io.ktor.server.request.receiveParameters
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post

internal fun Route.configureDatabaseReadRoutes(context: Context) {
    get("/api/database/list") {
        try {
            call.respondDatabaseData(DatabaseService.getAllDatabases(context))
        } catch (e: Exception) {
            call.respondDatabaseError(
                "database_operation_failed", "Could not list app SQLite databases",
                HttpStatusCode.InternalServerError
            )
        }
    }

    get("/api/database/tables") {
        val dbPath = call.resolveDatabasePath(context, call.request.queryParameters["dbName"]) ?: return@get

        try {
            val tables = DatabaseService.getTables(dbPath)
            call.respondDatabaseData(tables)
        } catch (e: Exception) {
            call.respondDatabaseError(
                "database_operation_failed", e.message ?: "Failed to get tables",
                HttpStatusCode.InternalServerError
            )
        }
    }

    get("/api/database/table/data") {
        val dbPath = call.resolveDatabasePath(context, call.request.queryParameters["dbName"]) ?: return@get
        val tableName = call.request.queryParameters["tableName"] ?: ""
        val limit = call.request.queryParameters["limit"]?.toIntOrNull() ?: 100
        val offset = call.request.queryParameters["offset"]?.toIntOrNull() ?: 0

        val result = DatabaseService.getTableData(dbPath, tableName, limit, offset)
        call.respondDatabaseResult(result)
    }

    get("/api/database/table/schema") {
        val dbPath = call.resolveDatabasePath(context, call.request.queryParameters["dbName"]) ?: return@get
        val tableName = call.request.queryParameters["tableName"] ?: ""

        val result = DatabaseService.getTableSchemaDetails(dbPath, tableName)
        call.respondDatabaseResult(result)
    }

    post("/api/database/query") {
        val params = call.receiveParameters()
        val dbPath = call.resolveDatabasePath(context, params["dbName"]) ?: return@post
        val query = params["query"] ?: ""

        val result = DatabaseService.executeQuery(dbPath, query)
        call.respondDatabaseResult(result)
    }

}
