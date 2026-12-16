package com.ashyaddon.utils;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.properties.Property;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Read-only lookups for Anti Nicker: Mojang profiles, crafty.gg names and skins, Coflnet auction sales. Call off the game thread. */
public final class NickLookups {
   private static final String MOJANG_BULK = "https://api.minecraftservices.com/minecraft/profile/lookup/bulk/byname";
   private static final String MOJANG_PROFILE = "https://sessionserver.mojang.com/session/minecraft/profile/";
   private static final String CRAFTY = "https://api.crafty.gg/api/v2/players/";
   private static final String CRAFTY_SKIN = "https://api.crafty.gg/api/v2/skins/";
   private static final String COFL_SOLD = "https://sky.coflnet.com/api/auctions/uid/%s/sold";
   private static final Duration TIMEOUT = Duration.ofSeconds(10L);
   private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build();

   private NickLookups() {
   }

   /** Lowercase name to compact uuid for every name Mojang knows. */
   public static Map<String, String> mojangOwners(List<String> names) throws Exception {
      JsonArray body = new JsonArray();
      names.forEach(body::add);
      HttpRequest request = HttpRequest.newBuilder(URI.create(MOJANG_BULK))
         .header("User-Agent", "Minecraft")
         .header("Content-Type", "application/json")
         .timeout(TIMEOUT)
         .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
         .build();
      HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() != 200) {
         throw new IllegalStateException("HTTP " + response.statusCode());
      }
      Map<String, String> owners = new HashMap<>();
      for (JsonElement element : JsonParser.parseString(response.body()).getAsJsonArray()) {
         JsonObject profile = element.getAsJsonObject();
         owners.put(profile.get("name").getAsString().toLowerCase(Locale.ROOT), profile.get("id").getAsString());
      }
      return owners;
   }

   public static String craftyOwner(String name) {
      try {
         String body = get(CRAFTY + URLEncoder.encode(name, StandardCharsets.UTF_8));
         JsonObject data = body == null ? null : data(body);
         return data != null && data.has("uuid") ? compact(data.get("uuid").getAsString()) : null;
      } catch (Exception e) {
         return null;
      }
   }

   public static String mojangName(String compactUuid) {
      try {
         String body = get(MOJANG_PROFILE + compactUuid);
         if (body == null || body.isBlank()) {
            return null;
         }
         JsonObject profile = JsonParser.parseString(body).getAsJsonObject();
         return profile.has("name") ? profile.get("name").getAsString() : null;
      } catch (Exception e) {
         return null;
      }
   }

   /** Compact uuid of whoever bought this item most recently on the auction house. */
   public static String lastBuyer(String itemUuid) {
      try {
         String body = get(String.format(Locale.ROOT, COFL_SOLD, URLEncoder.encode(itemUuid, StandardCharsets.UTF_8)));
         if (body == null) {
            return null;
         }
         String latest = null;
         String buyer = null;
         for (JsonElement element : JsonParser.parseString(body).getAsJsonArray()) {
            JsonObject sale = element.getAsJsonObject();
            if (!sale.has("buyer") || sale.get("buyer").isJsonNull() || !sale.has("timestamp")) {
               continue;
            }
            String when = sale.get("timestamp").getAsString();
            if (latest == null || when.compareTo(latest) > 0) {
               latest = when;
               buyer = compact(sale.get("buyer").getAsString());
            }
         }
         return buyer;
      } catch (Exception e) {
         return null;
      }
   }

   public static String currentSkin(String compactUuid) {
      try {
         String body = get(MOJANG_PROFILE + compactUuid);
         if (body == null || body.isBlank()) {
            return null;
         }
         JsonObject profile = JsonParser.parseString(body).getAsJsonObject();
         if (!profile.has("properties")) {
            return null;
         }
         List<Property> textures = new ArrayList<>();
         for (JsonElement element : profile.getAsJsonArray("properties")) {
            JsonObject property = element.getAsJsonObject();
            if ("textures".equals(property.get("name").getAsString())) {
               textures.add(new Property("textures", property.get("value").getAsString()));
            }
         }
         return skinHash(textures);
      } catch (Exception e) {
         return null;
      }
   }

   /** Players wearing this skin right now, if few enough wear it to mean anything; empty otherwise. */
   public static List<JsonObject> skinWearers(String hash, int rare) {
      try {
         String body = get(CRAFTY_SKIN + hash);
         JsonObject skin = body == null ? null : data(body);
         if (skin == null || !skin.has("id")) {
            return List.of();
         }
         int wearers = skin.has("players_count") ? skin.get("players_count").getAsInt() : Integer.MAX_VALUE;
         if (wearers > rare) {
            return List.of();
         }
         String list = get(CRAFTY_SKIN + skin.get("id").getAsString() + "/players");
         if (list == null) {
            return List.of();
         }
         List<JsonObject> out = new ArrayList<>();
         for (JsonElement element : JsonParser.parseString(list).getAsJsonObject().getAsJsonArray("data")) {
            out.add(element.getAsJsonObject());
         }
         return out;
      } catch (Exception e) {
         return List.of();
      }
   }

   /** The texture hash at the end of the skin url. */
   public static String skinHash(Collection<Property> textures) {
      for (Property property : textures) {
         try {
            String json = new String(Base64.getDecoder().decode(property.value()), StandardCharsets.UTF_8);
            JsonObject skin = JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("textures").getAsJsonObject("SKIN");
            if (skin != null && skin.has("url")) {
               String url = skin.get("url").getAsString();
               return url.substring(url.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
            }
         } catch (RuntimeException ignored) {
         }
      }
      return null;
   }

   /** SkyBlock item uuid, or a pet's uuid from its pet info. */
   public static void addItemUuid(ItemStack stack, List<String> into) {
      if (stack == null || stack.isEmpty()) {
         return;
      }
      CompoundTag data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
      String uuid = data.getStringOr("uuid", "");
      if (uuid.isEmpty()) {
         String pet = data.getStringOr("petInfo", "");
         if (!pet.isEmpty()) {
            try {
               JsonObject info = JsonParser.parseString(pet).getAsJsonObject();
               if (info.has("uuid") && info.get("uuid").isJsonPrimitive()) {
                  uuid = info.get("uuid").getAsString();
               }
            } catch (RuntimeException ignored) {
            }
         }
      }
      if (!uuid.isEmpty() && !into.contains(uuid)) {
         into.add(uuid);
      }
   }

   public static String compact(UUID id) {
      return compact(id.toString());
   }

   public static String compact(String uuid) {
      return uuid.replace("-", "").toLowerCase(Locale.ROOT);
   }

   private static JsonObject data(String body) {
      JsonObject root = JsonParser.parseString(body).getAsJsonObject();
      return root.has("data") && root.get("data").isJsonObject() ? root.getAsJsonObject("data") : null;
   }

   private static String get(String url) throws Exception {
      HttpRequest request = HttpRequest.newBuilder(URI.create(url))
         .header("User-Agent", "Minecraft")
         .header("Accept", "application/json")
         .timeout(TIMEOUT)
         .GET()
         .build();
      HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
      if (response.statusCode() == 404 || response.statusCode() == 204) {
         return null;
      }
      if (response.statusCode() != 200) {
         throw new IllegalStateException("HTTP " + response.statusCode());
      }
      return response.body();
   }
}
