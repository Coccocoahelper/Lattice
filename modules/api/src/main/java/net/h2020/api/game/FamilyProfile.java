package net.h2020.api.game;

/** How one family presents itself: the name on the lobby NPC, the menu title, the sidebar header and the icon. */
public final class FamilyProfile {
    public final GameFamily family;
    public String displayName;
    public String menuTitle;
    public String sidebarTitle;
    public net.minestom.server.item.Material icon;

    public FamilyProfile(GameFamily family, String displayName, String menuTitle, String sidebarTitle,
                         net.minestom.server.item.Material icon) {
        this.family = family;
        this.displayName = displayName;
        this.menuTitle = menuTitle;
        this.sidebarTitle = sidebarTitle;
        this.icon = icon;
    }

    public String colouredSidebarTitle() { return "\u00a7e\u00a7l" + sidebarTitle; }
    public String colouredMenuTitle() { return "\u00a78" + menuTitle; }
}
