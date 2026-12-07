package com.babbur.waypointer.catalog;

public record CatalogPublishRequest(
        String payload,
        String title,
        String description,
        Visibility visibility,
        String zoneId) {

    public enum Visibility {
        PUBLIC("public"),
        UNLISTED("unlisted");

        private final String wireName;

        Visibility(String wireName) {
            this.wireName = wireName;
        }

        public String wireName() {
            return wireName;
        }

        /** The visibility the catalog names {@code wireName}, or null for anything else. */
        public static Visibility fromWire(String wireName) {
            for (Visibility visibility : values()) {
                if (visibility.wireName.equals(wireName)) return visibility;
            }
            return null;
        }
    }
}
