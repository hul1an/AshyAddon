package com.ashyaddon.utils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.minecraft.world.scores.Scoreboard;
public final class ScoreboardUtils {
   private static final Pattern BAR = Pattern.compile("(?<![\\d/])(\\d{1,3})/(\\d{1,3})(?![\\d/])");
   private static final Comparator<PlayerScoreEntry> DISPLAY_ORDER = new Comparator<PlayerScoreEntry>() {
      public int compare(PlayerScoreEntry a, PlayerScoreEntry b) {
         int score = Integer.compare(b.value(), a.value());
         return score != 0 ? score : String.CASE_INSENSITIVE_ORDER.compare(a.owner(), b.owner());
      }
   };
   private static final Pattern DIGIT_RUN = Pattern.compile("\\d+");
   private static final Pattern LEGACY_CODE = Pattern.compile("(?i)§[0-9A-FK-OR]");
   private static final Pattern DUNGEON_KEYS = Pattern.compile("(?im)^\\s*keys:\\s*(.*)$");
   private static final Pattern DUNGEON_KEY_COUNT = Pattern.compile("(?i)\\b\\d+x\\b|[x✗✘✕×✓✔]");
   private static String cached = "";
   private static long cachedAt;
   private static List<Component> cachedRows = List.of();
   private static String cachedPlainSidebar = "";
   private static String cachedPlain = "";
   private static String cachedTitle = "";
   private static final Pattern PURSE = Pattern.compile("(?:Purse|Piggy): ([\\d,]+(?:\\.\\d+)?)");
   private static String keysReadFrom;
   private static boolean bloodKey;
   private static boolean witherKey;

   private ScoreboardUtils() {
   }

   public static String sidebarText() {
      long now = System.currentTimeMillis();
      if (now - cachedAt < 50L && !cached.isEmpty()) {
         return cached;
      } else {
         List<Component> rows = new ArrayList();
         String built = build(rows);
         cachedAt = now;
         if (!built.equals(cached)) {
            cached = built;
            cachedRows = List.copyOf(rows);
            cachedPlainSidebar = LEGACY_CODE.matcher(built).replaceAll("");
            cachedPlain = cachedPlainSidebar.toLowerCase(Locale.ROOT);
            int newline = built.indexOf(10);
            cachedTitle = LEGACY_CODE.matcher(newline < 0 ? built : built.substring(0, newline)).replaceAll("").toLowerCase(Locale.ROOT);
         }

         return cached;
      }
   }

   public static List<Component> sidebarRows() {
      sidebarText();
      return cachedRows;
   }

   public static String plainSidebar() {
      sidebarText();
      return cachedPlainSidebar;
   }

   public static double purse() {
      Matcher matcher = PURSE.matcher(plainSidebar());
      return matcher.find() ? Double.parseDouble(matcher.group(1).replace(",", "")) : Double.NaN;
   }

   public static boolean contains(String needle) {
      return plain().contains(needle.toLowerCase(Locale.ROOT));
   }

   public static boolean hasBloodKey() {
      return hasDungeonKey(0);
   }

   public static boolean hasWitherKey() {
      return hasDungeonKey(1);
   }

   public static boolean hasDungeonKey() {
      return hasBloodKey() || hasWitherKey();
   }

   public static String dungeonKeyDebug() {
      Matcher line = DUNGEON_KEYS.matcher(plainSidebar());
      return !line.find()
         ? "no Keys: line in sidebar=" + plainSidebar().replace('\n', '|')
         : "line=" + line.group(1) + " blood=" + hasBloodKey() + " wither=" + hasWitherKey();
   }

   public static String title() {
      sidebarText();
      return cachedTitle;
   }

   public static String plain() {
      sidebarText();
      return cachedPlain;
   }

   public static int[] health() {
      return health(sidebarText());
   }

   static int[] health(String text) {
      Matcher matcher = BAR.matcher(text);
      if (!matcher.find()) {
         return null;
      } else {
         try {
            return new int[]{Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))};
         } catch (NumberFormatException var3) {
            return null;
         }
      }
   }

   public static String levelNumber(ClientLevel level, Player player) {
      PlayerTeam team = level.getScoreboard().getPlayersTeam(player.getScoreboardName());
      if (team != null) {
         String suffix = lastNumber(team.getPlayerSuffix().getString());
         if (!suffix.isEmpty()) {
            return suffix;
         }
      }

      return lastNumber(player.getDisplayName().getString());
   }

   public static int belowNameHealth(ClientLevel level, Player player) {
      Scoreboard scoreboard = level.getScoreboard();
      Objective below = scoreboard.getDisplayObjective(DisplaySlot.BELOW_NAME);
      if (below == null) {
         return -1;
      } else {
         ReadOnlyScoreInfo info = scoreboard.getPlayerScoreInfo(player, below);
         return info == null ? -1 : info.value();
      }
   }

   private static String lastNumber(String text) {
      String clean = LEGACY_CODE.matcher(text).replaceAll("");
      String last = "";
      Matcher matcher = DIGIT_RUN.matcher(clean);

      while (matcher.find()) {
         last = matcher.group();
      }

      return last;
   }

   private static boolean hasDungeonKey(int field) {
      String sidebar = plainSidebar();
      if (sidebar != keysReadFrom) {
         bloodKey = readDungeonKey(sidebar, 0);
         witherKey = readDungeonKey(sidebar, 1);
         keysReadFrom = sidebar;
      }

      return field == 0 ? bloodKey : witherKey;
   }

   private static boolean readDungeonKey(String sidebar, int field) {
      Matcher line = DUNGEON_KEYS.matcher(sidebar);
      if (!line.find()) {
         return false;
      } else {
         Matcher count = DUNGEON_KEY_COUNT.matcher(line.group(1));

         for (int index = 0; count.find(); index++) {
            if (index == field) {
               char marker = count.group().charAt(0);
               return marker == 10003 || marker == 10004 || marker >= '1' && marker <= '9';
            }
         }

         return false;
      }
   }

   private static String build(List<Component> rows) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.level == null) {
         return "";
      } else {
         Scoreboard scoreboard = minecraft.level.getScoreboard();
         Objective objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR);
         if (objective == null) {
            return "";
         } else {
            StringBuilder out = new StringBuilder(objective.getDisplayName().getString()).append('\n');
            List<PlayerScoreEntry> entries = new ArrayList();

            for (PlayerScoreEntry entry : scoreboard.listPlayerScores(objective)) {
               if (!entry.isHidden()) {
                  entries.add(entry);
               }
            }

            entries.sort(DISPLAY_ORDER);
            if (entries.size() > 15) {
               entries = entries.subList(0, 15);
            }

            for (PlayerScoreEntry entryx : entries) {
               PlayerTeam team = scoreboard.getPlayersTeam(entryx.owner());
               MutableComponent row = Component.empty();
               if (team != null) {
                  row.append(team.getPlayerPrefix()).append(team.getPlayerSuffix());
                  out.append(team.getPlayerPrefix().getString()).append(team.getPlayerSuffix().getString());
               }

               rows.add(row);
               out.append('\n');
            }

            return out.toString();
         }
      }
   }
}
