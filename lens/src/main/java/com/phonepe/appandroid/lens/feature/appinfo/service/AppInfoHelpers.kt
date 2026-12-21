package com.phonepe.appandroid.lens.feature.appinfo.service

import android.content.pm.PermissionInfo
import com.phonepe.appandroid.lens.feature.appinfo.model.LibraryDetails
import com.phonepe.appandroid.lens.feature.appinfo.model.LibraryReport

internal fun isDangerousProtectionLevel(protectionLevel: Int): Boolean =
    protectionLevel and PermissionInfo.PROTECTION_MASK_BASE == PermissionInfo.PROTECTION_DANGEROUS

internal fun buildLibraryReport(libraries: List<LibraryDetails>): LibraryReport {
    val unique = libraries.distinctBy { Triple(it.groupId, it.artifactId, it.version) }
        .sortedWith(compareBy({ it.category }, { it.groupId }, { it.artifactId }, { it.version }))
    return LibraryReport(count = unique.size, libraries = unique)
}
