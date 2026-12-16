package com.ashyaddon.utils;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
public final class ItemTags {
   private static final Map<Integer, String> CLASS = new HashMap();
   private static final Set<Integer> WEAPON = Set.of(57869, 57882, 57863, 57867, 57868, 57870, 57875, 57890, 62003, 62002);
   private static final Pattern LEGACY_CODE = Pattern.compile("(?i)§[0-9A-FK-OR]");
   private static final Pattern TYPE_LINE = Pattern.compile(
      "\\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|SUPREME|ULTIMATE|ADMIN)\\b +(?<category>[A-Z]{2,}(?: [A-Z]{2,})*)"
   );
   private static final Pattern RARITY_LINE = Pattern.compile(
      "\\b(?<rarity>VERY SPECIAL|COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|SUPREME|ULTIMATE|ADMIN)\\b +[A-Z]{2,}"
   );
   private static final Set<String> MELEE_CATEGORIES = Set.of("SWORD", "LONGSWORD", "GAUNTLET");

   private ItemTags() {
   }

   private static void put(String name, int... codepoints) {
      for (int codepoint : codepoints) {
         CLASS.put(codepoint, name);
      }
   }

   public static String loreAfter(ItemStack stack, String label) {
      if (stack != null && !stack.isEmpty()) {
         ItemLore lore = (ItemLore)stack.get(DataComponents.LORE);
         if (lore == null) {
            return null;
         } else {
            for (Component line : lore.lines()) {
               String text = LEGACY_CODE.matcher(line.getString()).replaceAll("").strip();
               if (text.startsWith(label)) {
                  return text.substring(label.length()).strip();
               }
            }

            return null;
         }
      } else {
         return null;
      }
   }

   public static Set<String> classesOf(ItemStack stack) {
      Set<String> out = new LinkedHashSet();
      if (stack != null && !stack.isEmpty()) {
         ItemLore lore = (ItemLore)stack.get(DataComponents.LORE);
         if (lore == null) {
            return out;
         } else {
            for (Component line : lore.lines()) {
               String text = line.getString();
               int i = 0;

               while (i < text.length()) {
                  int codepoint = text.codePointAt(i);
                  String name = (String)CLASS.get(codepoint);
                  if (name != null) {
                     out.add(name);
                  }

                  i += Character.charCount(codepoint);
               }
            }

            return out;
         }
      } else {
         return out;
      }
   }

   public static boolean usableBy(ItemStack stack, String playerClass) {
      Set<String> classes = classesOf(stack);
      return classes.isEmpty() || playerClass != null && classes.contains(playerClass);
   }

   public static boolean isWeapon(ItemStack stack) {
      return weaponType(stack) >= 0;
   }

   public static boolean melee(ItemStack stack) {
      return stack != null && !stack.isEmpty()
         ? isWeapon(stack)
            || stack.is(net.minecraft.tags.ItemTags.SWORDS)
            || stack.is(net.minecraft.tags.ItemTags.AXES)
            || MELEE_CATEGORIES.contains(skyblockCategory(stack))
         : false;
   }

   public static String skyblockId(ItemStack stack) {
      return stack != null && !stack.isEmpty()
         ? ((CustomData)stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)).copyTag().getStringOr("id", "")
         : "";
   }

   public static boolean hasAbility(ItemStack stack, String ability) {
      if (stack != null && !stack.isEmpty()) {
         ItemLore lore = (ItemLore)stack.get(DataComponents.LORE);
         if (lore == null) {
            return false;
         } else {
            String wanted = "ability: " + ability.toLowerCase(Locale.ROOT);

            for (Component line : lore.lines()) {
               String text = LEGACY_CODE.matcher(line.getString()).replaceAll("").toLowerCase(Locale.ROOT);
               if (text.contains(wanted)) {
                  return true;
               }
            }

            return false;
         }
      } else {
         return false;
      }
   }

   public static String skyblockCategory(ItemStack stack) {
      if (stack != null && !stack.isEmpty()) {
         ItemLore lore = (ItemLore)stack.get(DataComponents.LORE);
         if (lore == null) {
            return "";
         } else {
            List<Component> lines = lore.lines();

            for (int i = lines.size() - 1; i >= 0; i--) {
               String category = categoryIn(((Component)lines.get(i)).getString());
               if (!category.isEmpty()) {
                  return category;
               }
            }

            return "";
         }
      } else {
         return "";
      }
   }

   static String categoryIn(String line) {
      if (line != null && !line.isEmpty()) {
         String text = LEGACY_CODE.matcher(line).replaceAll("").toUpperCase(Locale.ROOT);
         Matcher matcher = TYPE_LINE.matcher(text);
         return matcher.find() ? matcher.group("category") : "";
      } else {
         return "";
      }
   }

   public static String skyblockRarity(ItemStack stack) {
      if (stack != null && !stack.isEmpty()) {
         ItemLore lore = (ItemLore)stack.get(DataComponents.LORE);
         if (lore == null) {
            return "";
         } else {
            List<Component> lines = lore.lines();

            for (int i = lines.size() - 1; i >= 0; i--) {
               String rarity = rarityIn(((Component)lines.get(i)).getString());
               if (!rarity.isEmpty()) {
                  return rarity;
               }
            }

            return "";
         }
      } else {
         return "";
      }
   }

   static String rarityIn(String line) {
      if (line != null && !line.isEmpty()) {
         String text = LEGACY_CODE.matcher(line).replaceAll("").toUpperCase(Locale.ROOT);
         Matcher matcher = RARITY_LINE.matcher(text);
         return matcher.find() ? matcher.group("rarity") : "";
      } else {
         return "";
      }
   }

   public static boolean recombobulated(ItemStack stack) {
      return stack != null && !stack.isEmpty()
         ? ((CustomData)stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)).copyTag().getIntOr("rarity_upgrades", 0) > 0
         : false;
   }

   public static int weaponType(ItemStack stack) {
      if (stack != null && !stack.isEmpty()) {
         ItemLore lore = (ItemLore)stack.get(DataComponents.LORE);
         if (lore == null) {
            return -1;
         } else {
            for (Component line : lore.lines()) {
               String text = line.getString();
               int i = 0;

               while (i < text.length()) {
                  int codepoint = text.codePointAt(i);
                  if (WEAPON.contains(codepoint)) {
                     return codepoint;
                  }

                  i += Character.charCount(codepoint);
               }
            }

            return -1;
         }
      } else {
         return -1;
      }
   }

   public static boolean greyed(ItemStack stack) {
      if (stack != null && !stack.isEmpty()) {
         Identifier model = (Identifier)stack.get(DataComponents.ITEM_MODEL);
         return model != null && model.getPath().endsWith("_greyed");
      } else {
         return false;
      }
   }

   public static String playerClass() {
      LocalPlayer player = Minecraft.getInstance().player;
      if (player == null) {
         return null;
      } else {
         Inventory inventory = player.getInventory();
         Set<String> intersection = null;

         for (int slot = 9; slot <= 13; slot++) {
            ItemStack stack = slot == 13 ? player.getItemInHand(InteractionHand.MAIN_HAND) : inventory.getItem(slot);
            Set<String> classes = classesOf(stack);
            if (!classes.isEmpty()) {
               if (intersection == null) {
                  intersection = new LinkedHashSet(classes);
               } else {
                  intersection.retainAll(classes);
               }
            }
         }

         return intersection != null && intersection.size() == 1 ? (String)intersection.iterator().next() : null;
      }
   }

   static {
      put("knight", 57872, 57894);
      put("warrior", 57886, 57896);
      put("assassin", 57856, 57893);
      put("hunter", 57889, 57895);
      put("sorcerer", 57897);
      put("shaman", 57898);
   }
}
