package com.ashyaddon.utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
public final class SimonSaysSolver {
   public static final BlockPos START_BUTTON = new BlockPos(110, 121, 91);
   public static final List<BlockPos> GRID = List.of(
      new BlockPos(110, 123, 92),
      new BlockPos(110, 123, 93),
      new BlockPos(110, 123, 94),
      new BlockPos(110, 123, 95),
      new BlockPos(110, 122, 92),
      new BlockPos(110, 122, 93),
      new BlockPos(110, 122, 94),
      new BlockPos(110, 122, 95),
      new BlockPos(110, 121, 92),
      new BlockPos(110, 121, 93),
      new BlockPos(110, 121, 94),
      new BlockPos(110, 121, 95),
      new BlockPos(110, 120, 92),
      new BlockPos(110, 120, 93),
      new BlockPos(110, 120, 94),
      new BlockPos(110, 120, 95)
   );
   private static final List<BlockPos> clickInOrder = new ArrayList();
   private static int clickNeeded;
   private static boolean firstPhase = true;
   private static boolean skipExpected;
   private static boolean lateThirdReveal;
   private static int lastLanternTick = -1;
   private static long lastLanternServerTick = -1L;
   private static boolean settledFromSkip;
   private static final int SKIP_SHOWN_QUIET_TICKS = 2;
   private static final int SKIP_QUIET_TICKS = 20;
   private static int completions;
   private static int lastRound;

   private SimonSaysSolver() {
   }

   public static List<BlockPos> clickOrder() {
      return clickInOrder;
   }

   public static int clickNeeded() {
      return clickNeeded;
   }

   public static boolean firstPhase() {
      return firstPhase || lateThirdReveal;
   }

   public static void expectSkip() {
      skipExpected = true;
   }

   public static boolean skipPending() {
      return firstPhase && skipExpected;
   }

   public static void pressed(int index) {
      if (index + 1 > clickNeeded) {
         clickNeeded = index + 1;
      }
   }

   public static int completions() {
      return completions;
   }

   public static int lastRound() {
      return lastRound;
   }

   public static void reset() {
      clickInOrder.clear();
      clickNeeded = 0;
      lastLanternTick = -1;
      lastLanternServerTick = -1L;
      skipExpected = false;
      lateThirdReveal = false;
      settledFromSkip = false;
   }

   public static void onWorldLoad() {
      reset();
      firstPhase = true;
   }

   public static boolean powered(BlockState state) {
      return state.hasProperty(BlockStateProperties.POWERED) && (Boolean)state.getValue(BlockStateProperties.POWERED);
   }

   public static boolean roundUp(ClientLevel level) {
      int buttons = 0;

      for (BlockPos cell : GRID) {
         if (level.getBlockState(cell).getBlock() instanceof ButtonBlock) {
            buttons++;
         }
      }

      return buttons > 8;
   }

   public static void notTheFirstSequence(ClientLevel level) {
      int buttons = 0;

      for (BlockPos cell : GRID) {
         if (level.getBlockState(cell).getBlock() instanceof ButtonBlock) {
            buttons++;
         }
      }

      if (buttons > 8) {
         firstPhase = false;
      }
   }

   public static void onBlockUpdate(ClientLevel level, BlockPos pos, BlockState old, BlockState next) {
      if (pos.equals(START_BUTTON) && next.getBlock() instanceof ButtonBlock && powered(next)) {
         boolean keepSkip = skipExpected;
         reset();
         skipExpected = keepSkip;
         firstPhase = true;
      } else {
         int y = pos.getY();
         int z = pos.getZ();
         if (y >= 120 && y < 124 && z >= 92 && z < 96) {
            switch (pos.getX()) {
               case 110:
                  if (next.getBlock() == Blocks.AIR) {
                     int air = 1;

                     for (BlockPos cell : GRID) {
                        if (!cell.equals(pos) && level.getBlockState(cell).isAir()) {
                           air++;
                        }
                     }

                     if (air > 8) {
                        reset();
                     }
                  } else if (old.getBlock() instanceof ButtonBlock && powered(next)) {
                     int index = clickInOrder.indexOf(pos.east());
                     if (index < 0) {
                        return;
                     }

                     if (index + 1 < clickNeeded) {
                        return;
                     }

                     clickNeeded = index + 1;
                     if (clickNeeded >= clickInOrder.size()) {
                        lastRound = clickInOrder.size();
                        completions++;
                        reset();
                        firstPhase = false;
                     }
                  }
                  break;
               case 111:
                  if (next.getBlock() == Blocks.OBSIDIAN && old.getBlock() == Blocks.SEA_LANTERN && !clickInOrder.contains(pos)) {
                     clickInOrder.add(pos.immutable());
                     lastLanternTick = 0;
                     lastLanternServerTick = ServerClock.INSTANCE.getTicks();
                     if (lateThirdReveal && clickInOrder.size() == 3) {
                        clickInOrder.remove(0);
                     }

                     if (!firstPhase || skipExpected) {
                        return;
                     }

                     switch (clickInOrder.size()) {
                        case 2:
                           Collections.reverse(clickInOrder);
                           break;
                        case 3:
                           clickInOrder.remove(clickInOrder.size() - 2);
                     }
                  }
            }
         }
      }
   }

   public static void onTick(ClientLevel level) {
      if (!firstPhase) {
         if (lateThirdReveal) {
            if (lastLanternServerTick >= 0L && ServerClock.INSTANCE.getTicks() - lastLanternServerTick > 10L) {
               lateThirdReveal = false;
            }
         } else if (!settledFromSkip
            && clickNeeded == 0
            && clickInOrder.size() == 2
            && roundUp(level)
            && lastLanternServerTick >= 0L
            && ServerClock.INSTANCE.getTicks() - lastLanternServerTick <= 10L) {
            lateThirdReveal = true;
         }
      } else {
         boolean settled = skipExpected ? skipShown(level) : lastLanternTick++ > 10;
         if (settled) {
            int buttons = 0;

            for (BlockPos cell : GRID) {
               if (level.getBlockState(cell).getBlock() instanceof ButtonBlock) {
                  buttons++;
               }
            }

            if (buttons > 8) {
               if (skipExpected) {
                  if (clickInOrder.size() < 2) {
                     return;
                  }

                  List<BlockPos> lastTwo = List.copyOf(clickInOrder.subList(clickInOrder.size() - 2, clickInOrder.size()));
                  clickInOrder.clear();
                  clickInOrder.addAll(lastTwo);
                  skipExpected = false;
                  settledFromSkip = true;
               }

               firstPhase = false;
            }
         }
      }
   }

   private static boolean skipShown(ClientLevel level) {
      if (lastLanternServerTick < 0L) {
         return false;
      } else {
         long quiet = ServerClock.INSTANCE.getTicks() - lastLanternServerTick;
         return clickInOrder.size() >= 3 && quiet > 2L && !lanternLit(level) ? true : quiet > 20L;
      }
   }

   private static boolean lanternLit(ClientLevel level) {
      for (BlockPos cell : GRID) {
         if (level.getBlockState(cell.east()).getBlock() == Blocks.SEA_LANTERN) {
            return true;
         }
      }

      return false;
   }
}
