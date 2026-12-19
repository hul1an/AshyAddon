package com.ashyaddon.utils;

import com.odtheking.odin.utils.skyblock.Island;
import com.odtheking.odin.utils.skyblock.LocationUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Display.TextDisplay;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.skeleton.WitherSkeleton;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class SlayerBoss {
   private static final Pattern LEGACY_CODE = Pattern.compile("(?i)§[0-9A-FK-OR]");
   private static final Pattern NAMETAG = Pattern.compile(
      "(?<name>[A-Za-z' ]+?)(?: (?<tier>[IVX]+))?:?(?: (?<immune>IMMUNE))? (?<health>[\\d.,]+[kKmMbB]?)(?<hits> Hits)?"
   );
   private static final Pattern SPAWNED_BY = Pattern.compile("Spawned by: (?<name>\\S+)");
   private static final Pattern OWNED_BOSS = Pattern.compile("(?<name>\\w+)'s? SLAYER BOSS");
   private static final Pattern SPAWNED = Pattern.compile("SLAYER BOSS! The (?<name>[A-Za-z' ]+?) (?<tier>[IVX]+) spawned!");
   private static final long CLAIM_WINDOW = 15000L;
   private static final double CLAIM_RADIUS = 30.0;
   private static final int CLAIM_MAX_AGE = 400;
   private static final String IMMUNE = "IMMUNE";
   private static final Pattern TWINCLAWS = Pattern.compile("TWINCLAWS\\s*(?<left>[\\d.]+)?\\s*S?");
   private static final double TAG_RADIUS = 2.5;
   private static final double TAG_CLEARANCE = 3.0;
   private static final double INHERIT_RADIUS = 12.0;
   private static final long INHERIT_WINDOW = 30000L;
   private static final double[] BLOODFIEND_HEALTH = new double[]{625.0, 1100.0, 1800.0, 2400.0, 3000.0};
   private static volatile SlayerBoss.Attunement attunement;
   private static volatile long attunementAt;
   private static List<SlayerBoss.Sighting> sightings = List.of();
   private static Vec3 minePos;
   private static long mineAt;
   private static int lastTier;
   private static volatile int ownedBody = -1;
   private static volatile int hitBody = -1;
   private static SlayerBoss.Part claimPart;
   private static int claimTier;
   private static long claimAt;

   private SlayerBoss() {
   }

   public static List<SlayerBoss.Sighting> sightings() {
      return sightings;
   }

   public static SlayerBoss.Attunement attunement() {
      return attunement;
   }

   public static long attunementAt() {
      return attunementAt;
   }

   static double maxHealth(SlayerBoss.Part part, int tier) {
      if (part != SlayerBoss.Part.BLOODFIEND) {
         if (part == SlayerBoss.Part.SERAPH) {
            return switch (tier) {
               case 1 -> 300000.0;
               case 2 -> 1.2E7;
               case 3 -> 5.0E7;
               case 4 -> 2.1E8;
               default -> 0.0;
            };
         } else if (part == SlayerBoss.Part.BOSS) {
            return switch (tier) {
               case 1 -> 2500000.0;
               case 2 -> 1.0E7;
               case 3 -> 4.5E7;
               case 4 -> 1.5E8;
               default -> 0.0;
            };
         } else {
            return switch (tier) {
               case 1 -> 500000.0;
               case 2 -> 1750000.0;
               case 3 -> 5000000.0;
               case 4 -> 1.0E7;
               default -> 0.0;
            };
         }
      } else {
         return tier >= 1 && tier <= BLOODFIEND_HEALTH.length ? BLOODFIEND_HEALTH[tier - 1] : 0.0;
      }
   }

   static int maxHits(SlayerBoss.Part part, int tier) {
      if (part != SlayerBoss.Part.SERAPH) {
         return 0;
      } else {
         return switch (tier) {
            case 1 -> 15;
            case 2 -> 30;
            case 3 -> 60;
            case 4 -> 100;
            default -> 0;
         };
      }
   }

   static double parseHealth(String text) {
      if (text != null && !text.isEmpty()) {
         char suffix = text.charAt(text.length() - 1);

         double scale = switch (suffix) {
            case 'B', 'b' -> 1.0E9;
            case 'K', 'k' -> 1000.0;
            case 'M', 'm' -> 1000000.0;
            default -> 1.0;
         };
         String digits = scale == 1.0 ? text : text.substring(0, text.length() - 1);

         try {
            return Double.parseDouble(digits.replace(",", "")) * scale;
         } catch (NumberFormatException var6) {
            return -1.0;
         }
      } else {
         return -1.0;
      }
   }

   static SlayerBoss.Nametag parseNametag(String line) {
      return nametagOf(strip(line));
   }

   private static SlayerBoss.Nametag nametagOf(String plain) {
      Matcher matcher = NAMETAG.matcher(plain);
      if (!matcher.find()) {
         return null;
      } else {
         SlayerBoss.Part part = SlayerBoss.Part.byName(matcher.group("name").trim());
         if (part == null) {
            return null;
         } else {
            double value = parseHealth(matcher.group("health"));
            if (value < 0.0) {
               return null;
            } else {
               boolean immune = matcher.group("immune") != null;
               int tier = parseTier(matcher.group("tier"));
               return matcher.group("hits") == null
                  ? new SlayerBoss.Nametag(part, tier, value, -1, immune)
                  : new SlayerBoss.Nametag(part, tier, -1.0, (int)value, immune);
            }
         }
      }
   }

   static double parseTwinclaws(String line) {
      Matcher matcher = TWINCLAWS.matcher(strip(line).toUpperCase(Locale.ROOT));
      if (!matcher.find()) {
         return -1.0;
      } else {
         String left = matcher.group("left");
         if (left == null) {
            return 0.0;
         } else {
            try {
               return Double.parseDouble(left);
            } catch (NumberFormatException var4) {
               return 0.0;
            }
         }
      }
   }

   public static String parseOwner(String line) {
      String plain = strip(line);
      Matcher matcher = SPAWNED_BY.matcher(plain);
      if (matcher.find()) {
         return matcher.group("name");
      }

      // how the Bloodfiend's line reads
      Matcher boss = OWNED_BOSS.matcher(plain);
      return boss.find() ? boss.group("name") : null;
   }

   static int parseTier(String roman) {
      if (roman == null) {
         return 0;
      } else {
         return switch (roman) {
            case "I" -> 1;
            case "II" -> 2;
            case "III" -> 3;
            case "IV" -> 4;
            case "V" -> 5;
            default -> 0;
         };
      }
   }

   public static String nametagText(Entity entity) {
      if (entity instanceof TextDisplay display) {
         return strip(display.getText().getString());
      } else {
         return entity.hasCustomName() && entity.getCustomName() != null ? strip(entity.getCustomName().getString()) : null;
      }
   }

   static String strip(String text) {
      String plain = LEGACY_CODE.matcher(text).replaceAll("");
      StringBuilder out = null;

      for (int i = 0; i < plain.length(); i++) {
         char c = plain.charAt(i);
         char mapped = c;
         if (c >= 9398 && c <= 9423) {
            mapped = (char)(65 + (c - 9398));
         } else if (c >= 9424 && c <= 9449) {
            mapped = (char)(97 + (c - 9424));
         }

         if (mapped != c && out == null) {
            out = new StringBuilder(plain.length()).append(plain, 0, i);
         }

         if (out != null) {
            out.append(mapped);
         }
      }

      return (out == null ? plain : out.toString()).trim();
   }

   static SlayerBoss.Nametag parseSpawn(String line) {
      Matcher matcher = SPAWNED.matcher(strip(line));
      if (!matcher.find()) {
         return null;
      } else {
         SlayerBoss.Part part = SlayerBoss.Part.byName(matcher.group("name").trim());
         return part == null ? null : new SlayerBoss.Nametag(part, parseTier(matcher.group("tier")), -1.0, -1, false);
      }
   }

   public static void onChat(String message) {
      {
         SlayerBoss.Nametag spawned = parseSpawn(message);
         if (spawned != null) {
            claimPart = spawned.part();
            claimTier = spawned.tier();
            claimAt = System.currentTimeMillis();
            ownedBody = -1;
            hitBody = -1;
         }
      }
   }

   public static void onTick() {
      Minecraft minecraft = Minecraft.getInstance();
      ClientLevel level = minecraft.level;
      if (minecraft.player != null && level != null && (LocationUtils.INSTANCE.isCurrentArea(Island.CrimsonIsle) || LocationUtils.INSTANCE.isCurrentArea(Island.TheEnd) || LocationUtils.INSTANCE.isCurrentArea(Island.Rift))) {
         List<Entity> bodies = new ArrayList();
         List<Entity> tags = new ArrayList();
         List<String> texts = new ArrayList();

         for (Entity entity : level.entitiesForRendering()) {
            String text = nametagText(entity);
            if (text != null) {
               tags.add(entity);
               texts.add(text);
            }

            if (entity instanceof LivingEntity && !(entity instanceof ArmorStand) && (!(entity instanceof Player) || bloodfiendBody(entity))) {
               bodies.add(entity);
            }
         }

         if (bodies.isEmpty()) {
            sightings = List.of();
         } else {
            if (ownedBody >= 0 && level.getEntity(ownedBody) == null) {
               ownedBody = -1;
            }

            if (hitBody >= 0 && level.getEntity(hitBody) == null) {
               hitBody = -1;
            }

            if (claimPart != null && System.currentTimeMillis() - claimAt > 15000L) {
               claimPart = null;
            }

            String self = minecraft.player.getName().getString();
            List<SlayerBoss.Sighting> found = new ArrayList();
            Set<Integer> claimed = new HashSet();

            for (int i = 0; i < tags.size(); i++) {
               Entity tag = (Entity)tags.get(i);
               SlayerBoss.Nametag named = nametagOf((String)texts.get(i));
               if (named != null) {
                  Entity body = bodyUnder(tag, bodies);
                  if (body == null) {
                  } else if (claimed.add(body.getId())) {
                     found.add(read(body, named, tag, tags, texts, bodies, self));
                  }
               }
            }

            for (Entity body : bodies) {
               SlayerBoss.Part part = bySpecies(body);
               if (part != null && !claimed.contains(body.getId()) && !labelledAsAnother(body, tags, texts, part)) {
                  SlayerBoss.Sighting sighting = read(
                     body, new SlayerBoss.Nametag(part, part == SlayerBoss.Part.BLOODFIEND ? 0 : lastTier, -1.0, -1, false), null, tags, texts, bodies, self
                  );
                  if (sighting.mine()) {
                     claimed.add(body.getId());
                     found.add(sighting);
                  }
               }
            }

            sightings = Collections.unmodifiableList(found);
         }
      } else {
         sightings = List.of();
      }
   }

   private static boolean labelledAsAnother(Entity body, List<Entity> tags, List<String> texts, SlayerBoss.Part part) {
      Vec3 at = body.position();
      String wanted = part.wireName().toUpperCase(Locale.ROOT);

      for (int i = 0; i < tags.size(); i++) {
         Vec3 tagAt = ((Entity)tags.get(i)).position();
         double rise = tagAt.y - at.y;
         if (!(rise < -0.5) && !(rise > body.getBbHeight() + 3.0)) {
            double dx = tagAt.x - at.x;
            double dz = tagAt.z - at.z;
            if (!(dx * dx + dz * dz > 6.25)) {
               String text = (String)texts.get(i);
               if (text != null && text.contains("[Lv") && !text.toUpperCase(Locale.ROOT).contains(wanted)) {
                  return true;
               }
            }
         }
      }

      return false;
   }

   private static SlayerBoss.Part bySpecies(Entity body) {
      if (bloodfiendBody(body)) {
         return SlayerBoss.Part.BLOODFIEND;
      } else if (body instanceof WitherSkeleton) {
         return SlayerBoss.Part.QUAZII;
      } else {
         return body instanceof ZombifiedPiglin ? SlayerBoss.Part.TYPHOEUS : null;
      }
   }

   public static boolean bloodfiendBody(Entity entity) {
      if (entity instanceof Player player && !(player instanceof LocalPlayer)) {
         String name = player.getName().getString();
         return (name.trim().equals("Bloodfiend") || name.startsWith("Bloodfiend ")) && LocationUtils.INSTANCE.isCurrentArea(Island.Rift);
      } else {
         return false;
      }
   }

   public static void onSent(Packet<?> packet) {
      if (packet instanceof ServerboundAttackPacket attack) {
         ClientLevel level = Minecraft.getInstance().level;
         Entity target = level == null ? null : level.getEntity(attack.entityId());
         if (target != null && hitBody != target.getId() && ownedBody < 0) {
            boolean slayer = bloodfiendBody(target);

            for (SlayerBoss.Sighting sighting : sightings) {
               slayer |= sighting.body() == target;
            }

            if (slayer) {
               hitBody = target.getId();
            }
         }
      }
   }

   static int bloodfiendTier(double maxHealth) {
      for (int i = 0; i < BLOODFIEND_HEALTH.length; i++) {
         if (Math.abs(BLOODFIEND_HEALTH[i] - maxHealth) < 0.5) {
            return i + 1;
         }
      }

      return 0;
   }

   private static Entity bodyUnder(Entity tag, List<Entity> bodies) {
      Vec3 at = tag.position();
      Entity best = null;
      double bestSpread = Double.MAX_VALUE;
      double bestRise = Double.MAX_VALUE;

      for (Entity body : bodies) {
         Vec3 under = body.position();
         double rise = at.y - under.y;
         if (!(rise < -0.5) && !(rise > body.getBbHeight() + 3.0)) {
            double dx = at.x - under.x;
            double dz = at.z - under.z;
            double spread = dx * dx + dz * dz;
            if (!(spread > 6.25) && (best == null || beats(spread, rise, bestSpread, bestRise))) {
               bestSpread = spread;
               bestRise = rise;
               best = body;
            }
         }
      }

      return best;
   }

   static boolean beats(double spread, double rise, double bestSpread, double bestRise) {
      if (spread != bestSpread) {
         return spread < bestSpread;
      } else {
         boolean above = rise >= 0.0;
         boolean bestAbove = bestRise >= 0.0;
         return above != bestAbove ? above : Math.abs(rise) < Math.abs(bestRise);
      }
   }

   private static SlayerBoss.Sighting read(
      Entity body, SlayerBoss.Nametag named, Entity label, List<Entity> tags, List<String> texts, List<Entity> bodies, String self
   ) {
      Vec3 at = body.position();
      boolean owned = false;
      boolean disowned = false;
      boolean immune = named.immune();
      double health = named.health();
      int tier = named.tier();
      SlayerBoss.Attunement shield = null;
      double twinclaws = -1.0;
      Entity ownerLine = null;
      List<Entity> status = null;

      for (int i = 0; i < tags.size(); i++) {
         Entity tag = (Entity)tags.get(i);
         Vec3 tagAt = tag.position();
         double rise = tagAt.y - at.y;
         if (!(rise < -0.5) && !(rise > body.getBbHeight() + 3.0)) {
            double dx = tagAt.x - at.x;
            double dz = tagAt.z - at.z;
            if (!(dx * dx + dz * dz > 6.25)) {
               String text = (String)texts.get(i);
               if (text != null) {
                  String owner = parseOwner(text);
                  if (owner != null) {
                     if (bound(tag, body, named.part(), bodies)) {
                        ownerLine = tag;
                        if (owner.equalsIgnoreCase(self)) {
                           owned = true;
                        } else {
                           disowned = true;
                        }
                     }
                  } else if (text.toUpperCase(Locale.ROOT).contains("IMMUNE")) {
                     immune = true;
                  } else {
                     double claws = parseTwinclaws(text);
                     if (claws >= 0.0) {
                        if (bound(tag, body, named.part(), bodies)) {
                           twinclaws = claws;
                           status = withStatus(status, tag);
                        }
                     } else {
                        SlayerBoss.Nametag other = nametagOf(text);
                        if (other == null) {
                           SlayerBoss.Attunement worn = attunementIn(text);
                           if (worn != null) {
                              shield = worn;
                           } else {
                              if (bound(tag, body, named.part(), bodies) && !text.contains("❤") && !text.contains("[Lv")) {
                                 status = withStatus(status, tag);
                              }
                           }
                        } else if (health < 0.0 && other.part() == named.part()) {
                           health = other.health();
                           if (label == null) {
                              label = tag;
                           }

                           if (other.tier() > 0) {
                              tier = other.tier();
                           }
                        }
                     }
                  }
               }
            }
         }
      }

      if (named.part() == SlayerBoss.Part.BLOODFIEND && body instanceof LivingEntity living) {
         int byMax = bloodfiendTier(living.getAttributeBaseValue(Attributes.MAX_HEALTH));
         if (tier == 0) {
            tier = byMax;
         }

         if (health < 0.0 && byMax > 0) {
            health = living.getHealth();
         }
      }

      long now = System.currentTimeMillis();
      if (named.part() == SlayerBoss.Part.BOSS) {
         if (tier > 0) {
            lastTier = tier;
         }
      } else if (tier == 0 && named.part() != SlayerBoss.Part.BLOODFIEND) {
         tier = lastTier;
      }

      if (claimPart == named.part()
         && !disowned
         && ownedBody < 0
         && (claimTier == 0 || tier == 0 || claimTier == tier)
         && body.tickCount <= 400
         && Minecraft.getInstance().player != null
         && at.distanceToSqr(Minecraft.getInstance().player.position()) <= 900.0) {
         ownedBody = body.getId();
         claimPart = null;
      }

      boolean mine = owned
         || !disowned && body.getId() == ownedBody
         || !disowned && named.part() != SlayerBoss.Part.SERAPH && named.part() != SlayerBoss.Part.BLOODFIEND && inherits(at, now)
         || !disowned && ownedBody < 0 && body.getId() == hitBody;
      if (mine) {
         minePos = at;
         mineAt = now;
      }

      return new SlayerBoss.Sighting(
         body,
         named.part(),
         tier,
         health,
         maxHealth(named.part(), tier),
         mine,
         owned,
         immune,
         shield,
         named.hits(),
         maxHits(named.part(), tier),
         label,
         twinclaws,
         ownerLine,
         status == null ? List.of() : status
      );
   }

   private static boolean bound(Entity tag, Entity body, SlayerBoss.Part part, List<Entity> bodies) {
      if (part != SlayerBoss.Part.BLOODFIEND) {
         return bodyUnder(tag, bodies) == body;
      } else {
         List<Entity> fiends = new ArrayList(2);

         for (Entity other : bodies) {
            if (bloodfiendBody(other) || other == body) {
               fiends.add(other);
            }
         }

         return bodyUnder(tag, fiends) == body;
      }
   }

   private static List<Entity> withStatus(List<Entity> status, Entity tag) {
      List<Entity> out = (List<Entity>)(status == null ? new ArrayList(2) : status);
      int at = 0;

      while (at < out.size() && ((Entity)out.get(at)).getY() >= tag.getY()) {
         at++;
      }

      out.add(at, tag);
      return out;
   }

   private static boolean inherits(Vec3 at, long now) {
      return minePos != null && now - mineAt <= 30000L && at.distanceToSqr(minePos) <= 144.0;
   }

   public static void onReceived(Packet<?> packet) {
      if (packet instanceof ClientboundSetTitleTextPacket title) {
         SlayerBoss.Attunement named = attunementIn(strip(title.text().getString()));
         if (named != null) {
            attunement = named;
            attunementAt = System.currentTimeMillis();
         }
      }
   }

   static SlayerBoss.Attunement attunementIn(String line) {
      String upper = line.toUpperCase(Locale.ROOT);

      for (SlayerBoss.Attunement candidate : SlayerBoss.Attunement.values()) {
         if (upper.contains(candidate.name())) {
            return candidate;
         }
      }

      return null;
   }

   public static void onWorldChange() {
      sightings = List.of();
      attunement = null;
      minePos = null;
      lastTier = 0;
      ownedBody = -1;
      hitBody = -1;
      claimPart = null;
   }

   public static enum Attunement {
      ASHEN("Ashen", -11184811),
      SPIRIT("Spirit", -1),
      AURIC("Auric", -11702),
      CRYSTAL("Crystal", -11141121);

      private final String label;
      private final int argb;

      private Attunement(String label, int argb) {
         this.label = label;
         this.argb = argb;
      }

      public String label() {
         return this.label;
      }

      public int argb() {
         return this.argb;
      }
   }

   record Nametag(SlayerBoss.Part part, int tier, double health, int hits, boolean immune) {
   }

   public static enum Part {
      BOSS("Inferno Demonlord"),
      QUAZII("Quazii"),
      TYPHOEUS("Typhoeus"),
      SERAPH("Voidgloom Seraph"),
      BLOODFIEND("Riftstalker Bloodfiend");

      private final String wireName;

      private Part(String wireName) {
         this.wireName = wireName;
      }

      public String wireName() {
         return this.wireName;
      }

      public boolean shields(SlayerBoss.Attunement shield) {
         return switch (this) {
            case BOSS -> true;
            case QUAZII -> shield == SlayerBoss.Attunement.SPIRIT || shield == SlayerBoss.Attunement.CRYSTAL;
            case TYPHOEUS -> shield == SlayerBoss.Attunement.ASHEN || shield == SlayerBoss.Attunement.AURIC;
            case SERAPH, BLOODFIEND -> false;
         };
      }

      static SlayerBoss.Part byName(String name) {
         for (SlayerBoss.Part part : values()) {
            if (part.wireName.equalsIgnoreCase(name)) {
               return part;
            }
         }

         return "Bloodfiend".equalsIgnoreCase(name) ? BLOODFIEND : null;
      }
   }

   public record Sighting(
      Entity body,
      SlayerBoss.Part part,
      int tier,
      double health,
      double maxHealth,
      boolean mine,
      // our name is on its owner line; mine can also be a guess
      boolean owned,
      boolean immune,
      SlayerBoss.Attunement attunement,
      int hits,
      int maxHits,
      Entity label,
      double twinclaws,
      Entity ownerLine,
      List<Entity> status
   ) {
      public double fraction() {
         return this.known() ? Math.min(1.0, this.health / this.maxHealth) : 0.0;
      }

      public boolean shielded() {
         return this.hits > 0;
      }

      public double hitFraction() {
         return this.maxHits > 0 && this.hits > 0 ? Math.min(1.0, (double)this.hits / this.maxHits) : 0.0;
      }

      public boolean known() {
         return this.health >= 0.0 && this.maxHealth > 0.0;
      }

      public AABB box() {
         return this.body.getBoundingBox();
      }
   }
}
