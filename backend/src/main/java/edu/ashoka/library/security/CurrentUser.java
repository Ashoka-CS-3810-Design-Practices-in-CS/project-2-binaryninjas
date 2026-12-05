package edu.ashoka.library.security;

/** Authenticated principal carried in the security context. */
public record CurrentUser(long id, String email, String role) {
    public boolean isLibrarian() { return "LIBRARIAN".equals(role); }
}
