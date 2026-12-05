package edu.ashoka.library.core;

/**
 * A5 §5.4: decide(principal, list, action) -> ALLOW | FORBIDDEN | NOT_FOUND.
 * Global role is irrelevant (LIBRARIAN gets no special list rights).
 * NOT_FOUND hides the existence of private lists (ER5).
 */
public final class ListAccessPolicy {
    public enum Visibility { PRIVATE, SHARED, PUBLIC }
    public enum MemberRole { OWNER, EDITOR, VIEWER }
    public enum Action { VIEW, EDIT_ENTRIES, MANAGE_MEMBERS, CHANGE_VISIBILITY, DELETE }
    public enum Decision { ALLOW, FORBIDDEN, NOT_FOUND }

    private ListAccessPolicy() {}

    /** @param role the principal's membership role on the list, or null for a non-member */
    public static Decision decide(Visibility visibility, MemberRole role, Action action) {
        if (role == null) {
            if (visibility != Visibility.PUBLIC) return Decision.NOT_FOUND;
            return action == Action.VIEW ? Decision.ALLOW : Decision.FORBIDDEN; // implicit reader
        }
        return switch (action) {
            case VIEW -> Decision.ALLOW;
            case EDIT_ENTRIES -> (role == MemberRole.OWNER || role == MemberRole.EDITOR) ? Decision.ALLOW : Decision.FORBIDDEN;
            case MANAGE_MEMBERS, CHANGE_VISIBILITY, DELETE -> role == MemberRole.OWNER ? Decision.ALLOW : Decision.FORBIDDEN;
        };
    }
}
