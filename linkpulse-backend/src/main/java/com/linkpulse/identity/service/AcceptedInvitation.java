package com.linkpulse.identity.service;

import com.linkpulse.tenancy.service.WorkspaceAccess;

/**
 * @param workspace the workspace the user joined
 * @param session   only for a new account; someone who was already logged in keeps their session
 */
public record AcceptedInvitation(WorkspaceAccess workspace, Session session) {
}
