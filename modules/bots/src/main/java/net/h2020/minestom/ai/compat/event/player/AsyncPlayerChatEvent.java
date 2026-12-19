package net.h2020.minestom.ai.compat.event.player;

import net.h2020.minestom.ai.compat.entity.Player;
import net.h2020.minestom.ai.compat.event.Event;

public class AsyncPlayerChatEvent extends Event {
    private Player player;
    private String message;
    public AsyncPlayerChatEvent() {}
    public AsyncPlayerChatEvent(Player p, String m) { player = p; message = m; }
    public Player getPlayer() { return player; }
    public String getMessage() { return message; }
    public void setMessage(String m) { message = m; }
    public boolean isCancelled() { return false; }
    public void setCancelled(boolean b) { }
}
