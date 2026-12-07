package me.lovelace.lovecontracts.service;

import dev.lovelace.lovecore.api.LoveCore;
import dev.lovelace.lovecore.api.achievements.Achievements;
import me.lovelace.lovecontracts.LoveContracts;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Completion entitlement is queued in the same SQLite transaction, including offline finishes. */
public final class ContractAchievementRewards {
    /** Online players per SELECT: keeps the IN list far below any SQLite variable limit. */
    private static final int READ_CHUNK = 500;

    private ContractAchievementRewards() {}
    public static void enqueue(Connection c,UUID player,String achievement) throws SQLException {
        AchievementEntitlements.enqueue(c,player,achievement);
    }
    public static boolean allowed(UUID player,String achievement) {
        return achievement==null||achievement.isBlank()||LoveCore.service(Achievements.class).map(s->s.unlocked(player,achievement)).orElse(false);
    }

    /**
     * Every 5 s: one read for all online players, delivery on the main thread, one delete. The cycle flag is
     * released on EVERY way out. It used to be a per-player set that only the last hop of a three-hop chain cleared, so
     * any failure that was not an SQLException (a pool error, a disabled scheduler) left that player skipped for good.
     * One query per cycle also replaces one query per online player, nearly always for an empty table.
     */
    public static void startDelivery(LoveContracts plugin) {
        AtomicBoolean cycleRunning=new AtomicBoolean();
        Bukkit.getScheduler().runTaskTimer(plugin,()->{
            if(LoveCore.service(Achievements.class).isEmpty())return;
            List<UUID> online=Bukkit.getOnlinePlayers().stream().map(Player::getUniqueId).toList();
            if(online.isEmpty()||!cycleRunning.compareAndSet(false,true))return;
            try {
                Bukkit.getScheduler().runTaskAsynchronously(plugin,()->{
                    Map<UUID,List<String>> pending;
                    try(var c=plugin.getDatabase().getConnection()){
                        pending=readPending(c,online);
                    }catch(Exception error){
                        plugin.getLogger().warning("Cannot read achievement rewards: "+error.getMessage());
                        cycleRunning.set(false);return;
                    }
                    if(pending.isEmpty()){cycleRunning.set(false);return;}
                    try {
                        Bukkit.getScheduler().runTask(plugin,()->deliver(plugin,pending,cycleRunning));
                    }catch(RuntimeException error){cycleRunning.set(false);}
                });
            }catch(RuntimeException error){cycleRunning.set(false);}
        },20,100);
    }

    /** Main thread: the Achievements service is only touched here. Only entitlements that really unlocked are removed. */
    private static void deliver(LoveContracts plugin,Map<UUID,List<String>> pending,AtomicBoolean cycleRunning) {
        Map<UUID,List<String>> delivered=new HashMap<>();
        try {
            var service=LoveCore.service(Achievements.class);
            if(service.isPresent())for(var entry:pending.entrySet()){
                UUID id=entry.getKey();
                Player player=Bukkit.getPlayer(id);
                if(player==null||!player.isOnline())continue;
                for(String achievement:entry.getValue()){
                    try {
                        service.get().unlock(id,achievement);
                        if(service.get().unlocked(id,achievement))delivered.computeIfAbsent(id,k->new ArrayList<>()).add(achievement);
                    }catch(RuntimeException error){plugin.getLogger().warning("Cannot deliver achievement reward: "+error.getMessage());}
                }
            }
        }catch(RuntimeException error){plugin.getLogger().warning("Cannot deliver achievement rewards: "+error.getMessage());}
        if(delivered.isEmpty()){cycleRunning.set(false);return;}
        try {
            Bukkit.getScheduler().runTaskAsynchronously(plugin,()->{
                try(var c=plugin.getDatabase().getConnection()){
                    deleteDelivered(c,delivered);
                }catch(Exception error){
                    plugin.getLogger().warning("Cannot confirm achievement rewards: "+error.getMessage());
                }finally{cycleRunning.set(false);}
            });
        }catch(RuntimeException error){cycleRunning.set(false);}
    }

    /** Pending entitlements of the given players only; rows of offline players stay untouched and unread. */
    static Map<UUID,List<String>> readPending(Connection c,Collection<UUID> players) throws SQLException {
        Map<UUID,List<String>> pending=new HashMap<>();
        List<UUID> all=new ArrayList<>(players);
        for(int from=0;from<all.size();from+=READ_CHUNK){
            List<UUID> chunk=all.subList(from,Math.min(all.size(),from+READ_CHUNK));
            String marks=String.join(",",Collections.nCopies(chunk.size(),"?"));
            try(var q=c.prepareStatement("SELECT player,achievement FROM contract_achievement_rewards WHERE player IN ("+marks+")")){
                for(int i=0;i<chunk.size();i++)q.setString(i+1,chunk.get(i).toString());
                try(var rows=q.executeQuery()){
                    while(rows.next())pending.computeIfAbsent(UUID.fromString(rows.getString(1)),k->new ArrayList<>()).add(rows.getString(2));
                }
            }
        }
        return pending;
    }

    static void deleteDelivered(Connection c,Map<UUID,List<String>> delivered) throws SQLException {
        try(var q=c.prepareStatement("DELETE FROM contract_achievement_rewards WHERE player=? AND achievement=?")){
            for(var entry:delivered.entrySet())for(String achievement:entry.getValue()){
                q.setString(1,entry.getKey().toString());q.setString(2,achievement);q.addBatch();
            }
            q.executeBatch();
        }
    }
}
