package com.oakebase.organization.internal.error;

import com.oakebase.platform.api.error.ErrorCode;
import com.oakebase.platform.api.error.Problem;

/**
 * Everything this module can refuse, in one file.
 *
 * <p>Enumerable on purpose: a reader can see the complete set of failures without grepping throw
 * sites, and a client can be handed the list as documentation.
 *
 * <p>Not published in {@code api}. Other modules have no reason to branch on these — they call
 * the query interfaces, which return {@code Optional}. Only HTTP clients see the codes.
 */
public enum OrganizationError implements ErrorCode {

    ORGANIZATION_NOT_FOUND("ORGANIZATION.NOT_FOUND", Problem.NOT_FOUND,
            "No organization exists with that id."),
    ORGANIZATION_CODE_TAKEN("ORGANIZATION.CODE_TAKEN", Problem.CONFLICT,
            "Another organization already uses this code. Codes are unique system-wide and cannot be changed once set."),

    // ---- locations, org units, location types (core plan 25)

    ORGANIZATION_HAS_ACTIVE_LOCATIONS("ORGANIZATION.HAS_ACTIVE_LOCATIONS", Problem.CONFLICT,
            "The organization still has active locations. Archive them before archiving the organization."),
    ORGANIZATION_HAS_ACTIVE_ORG_UNITS("ORGANIZATION.HAS_ACTIVE_ORG_UNITS", Problem.CONFLICT,
            "The organization still has active org units. Archive them before archiving the organization."),

    LOCATION_NOT_FOUND("LOCATION.NOT_FOUND", Problem.NOT_FOUND,
            "No location exists with that id, or it is outside what the caller may see. Both are reported the same way."),
    LOCATION_CODE_TAKEN("LOCATION.CODE_TAKEN", Problem.CONFLICT,
            "Another location in this organization already uses this code. Codes are unique per organization and cannot be changed once set."),
    LOCATION_ORGANIZATION_INACTIVE("LOCATION.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived. Both are reported the same way so the response cannot be used to probe for existence."),
    LOCATION_IS_SYSTEM("LOCATION.IS_SYSTEM", Problem.CONFLICT,
            "This is the organization's system \"In transit\" location. It holds stock between a dispatch and its receiving and cannot be edited, moved, archived, granted on or used on a document."),
    LOCATION_PARENT_LOOP("LOCATION.PARENT_LOOP", Problem.CONFLICT,
            "A location cannot be placed inside itself or inside one of its own sub-locations. Pick a parent outside this location's branch of the tree."),
    LOCATION_PARENT_INACTIVE("LOCATION.PARENT_INACTIVE", Problem.CONFLICT,
            "The parent location is archived. Activate it first, or choose another parent."),
    LOCATION_TOO_DEEP("LOCATION.TOO_DEEP", Problem.CONFLICT,
            "Locations may be nested at most 12 levels deep, counting everything beneath the one being moved. Choose a parent closer to the top."),
    LOCATION_HAS_ACTIVE_CHILDREN("LOCATION.HAS_ACTIVE_CHILDREN", Problem.CONFLICT,
            "The location still has active sub-locations. Archive or move them first."),
    LOCATION_IN_USE("LOCATION.IN_USE", Problem.CONFLICT,
            "Something still depends on this location - stock in it, an open order or transfer - so it cannot be archived yet. The message lists what; clear those first."),
    LOCATION_ONE_ORG_UNIT_CHOICE("LOCATION.ONE_ORG_UNIT_CHOICE", Problem.VALIDATION,
            "A new location names its org unit by operatedByOrgUnitId or creates one with newOrgUnit - not both."),

    LOCATION_TYPE_NOT_FOUND("LOCATION_TYPE.NOT_FOUND", Problem.NOT_FOUND,
            "No usable location type has that id: it does not exist, is archived, or belongs to another company."),
    LOCATION_TYPE_CODE_TAKEN("LOCATION_TYPE.CODE_TAKEN", Problem.CONFLICT,
            "A system type or another type of this company already uses this code."),
    LOCATION_TYPE_IS_SYSTEM("LOCATION_TYPE.IS_SYSTEM", Problem.CONFLICT,
            "System location types are shared by every company and cannot be changed. Create a type of your own instead."),

    ORG_UNIT_NOT_FOUND("ORG_UNIT.NOT_FOUND", Problem.NOT_FOUND,
            "No org unit exists with that id, or it is outside what the caller may see. Both are reported the same way."),
    ORG_UNIT_CODE_TAKEN("ORG_UNIT.CODE_TAKEN", Problem.CONFLICT,
            "Another org unit in this organization already uses this code. Codes are unique per organization and cannot be changed once set."),
    ORG_UNIT_ORGANIZATION_INACTIVE("ORG_UNIT.ORGANIZATION_INACTIVE", Problem.CONFLICT,
            "The organization does not exist or is archived."),
    ORG_UNIT_INACTIVE("ORG_UNIT.INACTIVE", Problem.CONFLICT,
            "The org unit is archived. Activate it first, or choose another."),
    ORG_UNIT_PARENT_LOOP("ORG_UNIT.PARENT_LOOP", Problem.CONFLICT,
            "An org unit cannot be placed inside itself or inside one of its own sub-units."),
    ORG_UNIT_TOO_DEEP("ORG_UNIT.TOO_DEEP", Problem.CONFLICT,
            "Org units may be nested at most 12 levels deep, counting everything beneath the one being moved."),
    ORG_UNIT_HAS_ACTIVE_CHILDREN("ORG_UNIT.HAS_ACTIVE_CHILDREN", Problem.CONFLICT,
            "The org unit still has active sub-units. Archive or move them first."),
    ORG_UNIT_OPERATES_ACTIVE_LOCATIONS("ORG_UNIT.OPERATES_ACTIVE_LOCATIONS", Problem.CONFLICT,
            "The org unit still operates active locations. Move them to another org unit or archive them first.");

    private final String code;
    private final Problem problem;
    private final String description;

    OrganizationError(String code, Problem problem, String description) {
        this.code = code;
        this.problem = problem;
        this.description = description;
    }

    @Override
    public String code() {
        return code;
    }

    @Override
    public Problem problem() {
        return problem;
    }

    @Override
    public String description() {
        return description;
    }
}
