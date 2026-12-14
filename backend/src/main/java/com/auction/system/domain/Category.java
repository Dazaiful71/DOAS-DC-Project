package com.auction.system.domain;

public enum Category {
    ELECTRONICS("Electronics"), WATCHES("Watches"), FASHION("Fashion"), SNEAKERS("Sneakers"),
    COLLECTIBLES("Collectibles"), ART("Art"), JEWELRY("Jewelry"), HOME("Home & Living"),
    GAMING("Gaming"), MUSIC("Music & Audio"), SPORTS("Sports"), VEHICLES("Vehicles"),
    BOOKS("Books"), CAMERAS("Cameras"), OTHER("Other");

    private final String label;
    Category(String label) { this.label = label; }
    public String label() { return label; }

    public static Category parse(String raw) {
        if (raw == null) return OTHER;
        String s = raw.trim().toUpperCase().replace('&', ' ').replaceAll("[^A-Z]+", "_");
        for (Category c : values()) {
            if (c.name().equals(s) || c.label.equalsIgnoreCase(raw.trim())) return c;
        }
        for (Category c : values()) {
            if (s.startsWith(c.name()) || c.name().startsWith(s)) return c;
        }
        return OTHER;
    }
}
