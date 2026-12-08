package com.evolveum.midpoint.studio.impl.browse;

import com.evolveum.midpoint.studio.util.Localized;

/**
 * Archetypes (one per expression profile) that can be assigned to generated task.
 */
public enum ExpressionProfileArchetype implements Localized {

    UNDEFINED(null, "Undefined"),

    PROHIBITIVE("34fc5269-883a-4a7c-99d0-bd041622da6b", "Prohibitive"),

    SAFE("582e34b3-f82d-48b4-b0ad-1bb4fa1d5db0", "Safe"),

    REPORTING("496cab74-53f8-4fd3-9631-ca9b146ed04b", "Reporting"),

    CONFIGURATION("849f71a2-60ad-41a7-8e57-25456905d253", "Configuration"),

    PERMISSIVE("861b8a91-0e08-4d58-9c41-14f98913b20c", "Permissive");

    private final String oid;

    private final String displayName;

    ExpressionProfileArchetype(String oid, String displayName) {
        this.oid = oid;
        this.displayName = displayName;
    }

    public String getOid() {
        return oid;
    }

    public String getDisplayName() {
        return displayName;
    }

    @Override
    public String getKey() {
        return displayName;
    }
}
