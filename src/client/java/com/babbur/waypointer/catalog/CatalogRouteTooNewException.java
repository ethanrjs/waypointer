package com.babbur.waypointer.catalog;

public final class CatalogRouteTooNewException extends IllegalArgumentException {
    private final String requiredModVersion;
    private final transient CatalogRouteSummary route;

    CatalogRouteTooNewException(CatalogRouteSummary route) {
        super("Catalog route needs an unsupported codec version");
        this.requiredModVersion = route.requiredModVersion();
        this.route = route;
    }

    /** The route as the catalog describes it, so a screen can still show what it is. */
    public CatalogRouteSummary route() {
        return route;
    }

    public String requiredModVersion() {
        return requiredModVersion;
    }
}
