package com.budget.householdbook.domain.usecase

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedUploadRuleTest {
    @Test
    fun 서버에_없거나_내가_더_나중에_고친_내역만_올린다() {
        assertTrue(shouldUploadShared(localUpdatedAt = 100, remoteUpdatedAt = null))
        assertTrue(shouldUploadShared(localUpdatedAt = 101, remoteUpdatedAt = 100))
        assertTrue(shouldUploadShared(localUpdatedAt = 100, remoteUpdatedAt = 100))
    }

    @Test
    fun 상대가_더_나중에_고친_내역은_덮어쓰지_않는다() {
        assertFalse(shouldUploadShared(localUpdatedAt = 100, remoteUpdatedAt = 101))
    }
}
