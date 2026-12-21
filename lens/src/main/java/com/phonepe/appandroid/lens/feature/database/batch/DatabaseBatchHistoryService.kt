package com.phonepe.appandroid.lens.feature.database.batch

import kotlinx.serialization.Serializable

import android.content.Context
import com.phonepe.appandroid.lens.core.logging.LensLogger as Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Batch Query History Service
 * 
 * Manages persistent storage of batch execution history using SharedPreferences.
 * Implements LRU (Least Recently Used) eviction strategy to keep last 10 batches.
 * 
 * Storage Format: JSON array of BatchHistoryEntry objects
 * Storage Key: "devtools_batch_history"
 * Max Size: 10 entries
 */
internal object DatabaseBatchHistoryService {
    
    private const val TAG = "BatchQueryHistory"
    private const val PREFS_NAME = "devtools_batch_history"
    private const val KEY_HISTORY = "history"
    private const val MAX_HISTORY_SIZE = 10
    
    /**
     * Represents a batch execution history entry.
     * 
     * This is a simplified version of BatchResult optimized for storage.
     * Stores essential information about the batch execution without full query results.
     * 
     * @property batchId Unique identifier for this batch
     * @property timestamp When this batch was executed (epoch milliseconds)
     * @property description Optional user-provided description of the batch
     * @property totalQueries Total number of queries in the batch
     * @property successfulQueries Number of queries that executed successfully
     * @property failedQueries Number of queries that failed
     * @property executionTimeMs Total execution time in milliseconds
     * @property queries List of query items (with db name and SQL)
     * @property success Whether the entire batch completed without errors
     * @property stoppedAtIndex Index where execution stopped (if error occurred)
     */
    data class BatchHistoryEntry(
        val batchId: String,
        val timestamp: Long,
        val description: String?,
        val totalQueries: Int,
        val successfulQueries: Int,
        val failedQueries: Int,
        val executionTimeMs: Long,
        val queries: List<QueryItem>,
        val success: Boolean,
        val stoppedAtIndex: Int?
    ) {
        fun toResponse() = BatchHistoryResponse(
            batchId, timestamp, description, totalQueries, successfulQueries, failedQueries,
            executionTimeMs, queries, BatchHistoryResult(success, stoppedAtIndex)
        )

        /**
         * Convert to JSON for storage.
         */
        fun toJson(): JSONObject {
            return JSONObject().apply {
                put("batchId", batchId)
                put("timestamp", timestamp)
                put("description", description ?: JSONObject.NULL)
                put("totalQueries", totalQueries)
                put("successfulQueries", successfulQueries)
                put("failedQueries", failedQueries)
                put("executionTimeMs", executionTimeMs)
                put("queries", JSONArray().apply {
                    queries.forEach { put(it.toJson()) }
                })
                put("result", JSONObject().apply {
                    put("success", success)
                    put("stoppedAtIndex", stoppedAtIndex ?: JSONObject.NULL)
                })
            }
        }
        
        companion object {
            /**
             * Parse BatchHistoryEntry from JSON.
             * 
             * @param json The JSON object to parse
             * @return Parsed BatchHistoryEntry
             * @throws org.json.JSONException if JSON is malformed
             */
            fun fromJson(json: JSONObject): BatchHistoryEntry {
                val queriesArray = json.getJSONArray("queries")
                val queries = mutableListOf<QueryItem>()
                for (i in 0 until queriesArray.length()) {
                    queries.add(QueryItem.fromJson(queriesArray.getJSONObject(i), i))
                }
                
                val result = json.getJSONObject("result")
                val stoppedAtIndex = result.optInt("stoppedAtIndex", -1)
                
                return BatchHistoryEntry(
                    batchId = json.getString("batchId"),
                    timestamp = json.getLong("timestamp"),
                    description = json.optString("description", null),
                    totalQueries = json.getInt("totalQueries"),
                    successfulQueries = json.getInt("successfulQueries"),
                    failedQueries = json.getInt("failedQueries"),
                    executionTimeMs = json.getLong("executionTimeMs"),
                    queries = queries,
                    success = result.getBoolean("success"),
                    stoppedAtIndex = if (stoppedAtIndex >= 0) stoppedAtIndex else null
                )
            }
        }
    }
    
    @Serializable
    data class BatchHistoryResponse(
        val batchId: String,
        val timestamp: Long,
        val description: String?,
        val totalQueries: Int,
        val successfulQueries: Int,
        val failedQueries: Int,
        val executionTimeMs: Long,
        val queries: List<QueryItem>,
        val result: BatchHistoryResult
    )

    @Serializable
    data class BatchHistoryResult(val success: Boolean, val stoppedAtIndex: Int?)

    /**
     * Add a batch execution to history.
     * 
     * LRU Implementation:
     * - New entry is added to the TOP of the list (index 0)
     * - If list size exceeds MAX_HISTORY_SIZE (10), the oldest entry is removed
     * - Newest entries are always at the beginning
     * 
     * This method is called IMMEDIATELY after batch execution, regardless of success/failure.
     * 
     * @param context Android context for SharedPreferences access
     * @param batchRequest The original batch request
     * @param batchResult The execution result
     */
    fun addToHistory(context: Context, batchRequest: BatchQueryRequest, batchResult: BatchResult) {
        try {
            Log.d(TAG, "=== ADD TO HISTORY ===")
            Log.d(TAG, "Batch ID: ${batchResult.batchId}")
            
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            
            // Create history entry
            val entry = BatchHistoryEntry(
                batchId = batchResult.batchId,
                timestamp = batchRequest.timestamp,
                description = batchRequest.description,
                totalQueries = batchResult.totalQueries,
                successfulQueries = batchResult.successfulQueries,
                failedQueries = batchResult.failedQueries,
                executionTimeMs = batchResult.executionTimeMs,
                queries = batchRequest.queries,
                success = batchResult.success,
                stoppedAtIndex = batchResult.stoppedAtIndex
            )
            
            // Load existing history
            val historyJson = prefs.getString(KEY_HISTORY, null)
            val historyArray = if (historyJson != null) {
                try {
                    JSONArray(historyJson)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse existing history, resetting", e)
                    JSONArray()
                }
            } else {
                JSONArray()
            }
            
            // Convert to mutable list
            val historyList = mutableListOf<BatchHistoryEntry>()
            for (i in 0 until historyArray.length()) {
                try {
                    historyList.add(BatchHistoryEntry.fromJson(historyArray.getJSONObject(i)))
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse history entry at index $i, skipping", e)
                }
            }
            
            Log.d(TAG, "Current history size: ${historyList.size}")
            
            // LRU: Add new entry at the TOP (index 0)
            historyList.add(0, entry)
            Log.d(TAG, "Added new entry at index 0")
            
            // LRU Eviction: Remove oldest entries if size exceeds limit
            while (historyList.size > MAX_HISTORY_SIZE) {
                val removed = historyList.removeAt(historyList.size - 1)
                Log.d(TAG, "Evicted oldest entry: ${removed.batchId} (LRU)")
            }
            
            Log.d(TAG, "New history size: ${historyList.size}")
            
            // Convert back to JSON
            val newHistoryArray = JSONArray()
            historyList.forEach { newHistoryArray.put(it.toJson()) }
            
            // Save to SharedPreferences
            prefs.edit()
                .putString(KEY_HISTORY, newHistoryArray.toString())
                .apply()
            
            Log.d(TAG, "History saved successfully")
            Log.d(TAG, "=== ADD TO HISTORY COMPLETE ===")
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add batch to history", e)
            // Don't throw - history failure shouldn't break batch execution
        }
    }
    
    /**
     * Get all batch execution history (newest first).
     * 
     * @param context Android context for SharedPreferences access
     * @return List of BatchHistoryEntry, sorted by timestamp (newest first)
     */
    fun getHistory(context: Context): List<BatchHistoryEntry> {
        try {
            Log.d(TAG, "=== GET HISTORY ===")
            
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val historyJson = prefs.getString(KEY_HISTORY, null)
            
            if (historyJson == null) {
                Log.d(TAG, "No history found")
                return emptyList()
            }
            
            val historyArray = JSONArray(historyJson)
            val historyList = mutableListOf<BatchHistoryEntry>()
            
            for (i in 0 until historyArray.length()) {
                try {
                    historyList.add(BatchHistoryEntry.fromJson(historyArray.getJSONObject(i)))
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to parse history entry at index $i, skipping", e)
                }
            }
            
            Log.d(TAG, "Loaded ${historyList.size} history entries")
            Log.d(TAG, "=== GET HISTORY COMPLETE ===")
            
            return historyList
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load history", e)
            return emptyList()
        }
    }
    
    /**
     * Get a specific batch from history by ID.
     * 
     * @param context Android context for SharedPreferences access
     * @param batchId The batch ID to search for
     * @return BatchHistoryEntry if found, null otherwise
     */
    fun getHistoryEntry(context: Context, batchId: String): BatchHistoryEntry? {
        return getHistory(context).find { it.batchId == batchId }
    }
    
    /**
     * Clear all batch execution history.
     * 
     * @param context Android context for SharedPreferences access
     */
    fun clearHistory(context: Context) {
        try {
            Log.d(TAG, "=== CLEAR HISTORY ===")
            
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().remove(KEY_HISTORY).apply()
            
            Log.d(TAG, "History cleared successfully")
            Log.d(TAG, "=== CLEAR HISTORY COMPLETE ===")
            
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear history", e)
            throw e
        }
    }
    
    /**
     * Get history statistics.
     * 
     * @param context Android context for SharedPreferences access
     */
    fun getHistoryStats(context: Context): BatchHistoryStats {
        val history = getHistory(context)
        
        if (history.isEmpty()) {
            return BatchHistoryStats(0, 0, 0, 0, 0.0, 0L)
        }
        
        val totalBatches = history.size
        val totalQueries = history.sumOf { it.totalQueries }
        val successfulBatches = history.count { it.success }
        val failedBatches = history.count { !it.success }
        val successRate = (successfulBatches.toDouble() / totalBatches.toDouble()) * 100.0
        val avgExecutionTime = history.map { it.executionTimeMs }.average().toLong()
        
        return BatchHistoryStats(totalBatches, totalQueries, successfulBatches, failedBatches, successRate, avgExecutionTime)
    }

    @Serializable
    data class BatchHistoryStats(
        val totalBatches: Int, val totalQueries: Int, val successfulBatches: Int, val failedBatches: Int,
        val successRate: Double, val avgExecutionTime: Long
    )
}
