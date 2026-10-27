package com.comunic.session

class PermissionManager(
    private val sessionManager: SessionManager
) {

    fun canDeleteMedia(): Boolean {
        if (!sessionManager.isRoleControlEnabled()) return true

        return when (sessionManager.getUserMode()) {
            UserMode.PATIENT -> false
            UserMode.TUTOR -> true
            //UserMode.PROFESSIONAL -> false
        }
    }

    fun canEditMedia(): Boolean {
        if (!sessionManager.isRoleControlEnabled()) return true

        return when (sessionManager.getUserMode()) {
            UserMode.PATIENT -> false
            UserMode.TUTOR -> true
            //UserMode.PROFESSIONAL -> false
        }
    }

    fun canCreateMedia(): Boolean {
        return when (sessionManager.getUserMode()) {
            UserMode.PATIENT -> true
            UserMode.TUTOR -> true
            //UserMode.PROFESSIONAL -> true
        }
    }

    fun canImportExport(): Boolean {
        return when (sessionManager.getUserMode()) {
            UserMode.PATIENT -> true
            UserMode.TUTOR -> true
            //UserMode.PROFESSIONAL -> true
        }
    }

    fun canAccessTrash(): Boolean {
        if (!sessionManager.isRoleControlEnabled()) return true

        return when (sessionManager.getUserMode()) {
            UserMode.PATIENT -> false
            UserMode.TUTOR -> true
            //UserMode.PROFESSIONAL -> false
        }
    }

    fun canManageProfiles(): Boolean {
        return when (sessionManager.getUserMode()) {
            UserMode.PATIENT -> true
            UserMode.TUTOR -> true
            //UserMode.PROFESSIONAL -> false
        }
    }

    // =========================
    // CATEGORÍAS
    // =========================

    fun canDeleteCategory(): Boolean {
        if (!sessionManager.isRoleControlEnabled()) return true

        return sessionManager.isTutor()
    }

    fun canRemoveItemFromCategory(): Boolean {
        if (!sessionManager.isRoleControlEnabled()) return true

        return sessionManager.isTutor()
    }

    fun canDisablePacks(): Boolean {
        if (!sessionManager.isRoleControlEnabled()) return true

        return sessionManager.isTutor()
    }
}