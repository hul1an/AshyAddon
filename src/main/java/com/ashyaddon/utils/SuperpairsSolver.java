package com.ashyaddon.utils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
public final class SuperpairsSolver {
   private final Map<Integer, String> known = new LinkedHashMap();
   private final Set<Integer> solved = new HashSet();
   private final List<Integer> turn = new ArrayList();

   public void reset() {
      this.known.clear();
      this.solved.clear();
      this.turn.clear();
   }

   public Map<Integer, String> known() {
      return Map.copyOf(this.known);
   }

   public Set<Integer> solved() {
      return Set.copyOf(this.solved);
   }

   public List<Integer> turn() {
      return List.copyOf(this.turn);
   }

   public void reveal(int slot, String name) {
      this.known.put(slot, name);
   }

   public void markSolved(int first, int second) {
      this.solved.add(first);
      this.solved.add(second);
   }

   public void endTurn() {
      this.turn.clear();
   }

   public void clicked(int slot) {
      this.turn.add(slot);
   }

   public boolean midTurn() {
      return this.turn.size() == 1;
   }

   public int nextClick(Set<Integer> faceDown) {
      if (this.turn.size() >= 2) {
         return -1;
      } else if (this.turn.size() == 1) {
         return this.secondClick(faceDown, (Integer)this.turn.get(0));
      } else {
         int pairFirst = this.knownPairFirst(faceDown);
         return pairFirst != -1 ? pairFirst : this.firstUnknown(faceDown);
      }
   }

   private int secondClick(Set<Integer> faceDown, int first) {
      String name = (String)this.known.get(first);
      if (name != null) {
         for (Map.Entry<Integer, String> entry : this.known.entrySet()) {
            int slot = entry.getKey();
            if (slot != first && name.equals(entry.getValue()) && this.clickable(faceDown, slot)) {
               return slot;
            }
         }
      }

      int unknown = this.firstUnknown(faceDown);
      if (unknown != -1) {
         return unknown;
      } else {
         for (int slot : faceDown) {
            if (slot != first && this.clickable(faceDown, slot)) {
               return slot;
            }
         }

         return -1;
      }
   }

   private int knownPairFirst(Set<Integer> faceDown) {
      Map<String, Integer> seen = new HashMap();

      for (Map.Entry<Integer, String> entry : this.known.entrySet()) {
         int slot = entry.getKey();
         if (this.clickable(faceDown, slot)) {
            Integer other = (Integer)seen.putIfAbsent(entry.getValue(), slot);
            if (other != null) {
               return other;
            }
         }
      }

      return -1;
   }

   private int firstUnknown(Set<Integer> faceDown) {
      for (int slot : faceDown) {
         if (this.clickable(faceDown, slot) && !this.known.containsKey(slot)) {
            return slot;
         }
      }

      return -1;
   }

   private boolean clickable(Set<Integer> faceDown, int slot) {
      return faceDown.contains(slot) && !this.solved.contains(slot);
   }

   public static String cardBack(Map<Integer, String> playArea) {
      Map<String, Integer> counts = new HashMap();

      for (String name : playArea.values()) {
         counts.merge(name, 1, Integer::sum);
      }

      String best = null;
      int bestCount = 2;

      for (Map.Entry<String, Integer> entry : counts.entrySet()) {
         if (entry.getValue() > bestCount) {
            best = entry.getKey();
            bestCount = entry.getValue();
         }
      }

      return best;
   }
}
