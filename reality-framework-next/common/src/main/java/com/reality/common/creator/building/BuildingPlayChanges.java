package com.reality.common.creator.building;

import java.util.*;

/** Rebase only actual gameplay differences when an author changes the baseline.
 * Immutable slice identity skips unchanged regions; no world or inventory access. */
final class BuildingPlayChanges {
    private BuildingPlayChanges(){}
    static BuildingScene.Recording rebase(BuildingScene.Recording oldBase,BuildingScene.Recording play,BuildingScene.Recording nextBase){
        if(play==null||nextBase==null)return null;
        if(oldBase==nextBase)return play;
        var result=nextBase;
        var cards=new ArrayList<String>();if(!nextBase.config().rootRemoved())cards.add("base");nextBase.config().phases().forEach(p->cards.add(p.id()));
        for(String card:cards){
            var before=BuildingCellMap.copyOf(card.equals("base")?oldBase.base():oldBase.states().getOrDefault(card,Map.of()));
            var after=BuildingCellMap.copyOf(card.equals("base")?play.base():play.states().getOrDefault(card,Map.of()));
            var changes=new LinkedHashMap<String,BuildingScene.Cell>();var actuals=new LinkedHashMap<String,BuildingScene.Cell>();var box=nextBase.config().boxFor(card);
            for(var row:after.storageSlices().entrySet()){
                var previous=before.storageSlices().get(row.getKey());if(previous==row.getValue())continue;
                for(var cell:row.getValue().entrySet()){
                    if(previous!=null&&Objects.equals(previous.get(cell.getKey()),cell.getValue())||!box.contains(BuildingScene.Pos.parse(cell.getKey())))continue;
                    changes.put(cell.getKey(),cell.getValue());actuals.put(cell.getKey(),Objects.requireNonNull(play.original().get(cell.getKey())));
                }
            }
            if(!changes.isEmpty())result=result.capture(card,actuals,changes);
        }
        return result==nextBase?null:result;
    }
    static BuildingScene.Recording restore(BuildingScene.Recording base,BuildingScene.Recording play,String card){
        base.config().boxFor(card);if(play==null)return null;
        var states=new LinkedHashMap<>(play.states());if(!card.equals("base")){if(base.states().containsKey(card))states.put(card,base.states().get(card));else states.remove(card);}
        var initialized=new LinkedHashMap<>(play.initialized());
        if(base.initialized().containsKey(card))initialized.put(card,base.initialized().get(card));else initialized.remove(card);
        var first=card.equals("base")?base.base():play.base();
        // Compare slice identities before contents: restoring a large unchanged card
        // must not enumerate every cell. Extra originals are no longer needed when
        // the last gameplay difference is gone; use the exact published snapshot.
        if(sameCells(first,base.base())&&sameStates(states,base.states())&&initialized.equals(base.initialized()))return null;
        // Other changed cards may still need their captured original coordinates.
        return new BuildingScene.Recording(base.config(),play.original(),first,states,initialized);
    }
    private static boolean sameStates(Map<String,Map<String,BuildingScene.Cell>> left,Map<String,Map<String,BuildingScene.Cell>> right){
        if(!left.keySet().equals(right.keySet()))return false;
        for(var row:left.entrySet())if(!sameCells(row.getValue(),right.get(row.getKey())))return false;
        return true;
    }
    private static boolean sameCells(Map<String,BuildingScene.Cell> left,Map<String,BuildingScene.Cell> right){
        if(left==right)return true;
        var a=BuildingCellMap.copyOf(left).storageSlices();var b=BuildingCellMap.copyOf(right).storageSlices();
        if(!a.keySet().equals(b.keySet()))return false;
        for(var row:a.entrySet()){var other=b.get(row.getKey());if(row.getValue()!=other&&!row.getValue().equals(other))return false;}
        return true;
    }
}
