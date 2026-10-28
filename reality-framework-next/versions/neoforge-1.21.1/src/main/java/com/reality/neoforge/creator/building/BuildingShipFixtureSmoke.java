package com.reality.neoforge.creator.building;

import com.reality.common.creator.building.BuildingScene;
import com.reality.common.creator.building.BuildingSceneStore;

import com.reality.neoforge.RealityMod;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import java.nio.file.*;
import java.util.*;

/** Read only the project-owned copy. This helper is excluded from release jars. */
final class BuildingShipFixtureSmoke {
    static final String SOURCE_ID="6fe58b05-e42c-4e6e-8a82-5a847ed6f3dd";
    static BuildingScene.Recording load(String id,String dimension,String variable,String domain)throws Exception {
        Path path=Path.of(System.getProperty("reality.shipStressData")).toRealPath();
        if(!path.getFileName().toString().equals("ship-p93-fixture")||!path.getParent().getFileName().toString().equals("evidence"))throw new IllegalArgumentException("Not an isolated ship fixture");
        BuildingScene.Recording input;
        try(var store=new BuildingSceneStore(path)){input=Objects.requireNonNull(store.get(SOURCE_ID),"Missing ship card").draft();}
        var source=input.config();var box=source.phases().getFirst().box();
        var phases=new ArrayList<BuildingScene.Phase>();var checks=new ArrayList<BuildingScene.Check>();var links=new ArrayList<BuildingScene.Link>();
        int i=0;for(var phase:source.phases()){
            phases.add(new BuildingScene.Phase(phase.id(),phase.name(),++i,"all",List.of(),phase.box(),phase.empty()));
            String check=UUID.randomUUID().toString();checks.add(new BuildingScene.Check(check,"QA selection "+i,i,"all",List.of(new BuildingScene.Condition(domain,variable,"==",i))));
            links.add(new BuildingScene.Link(UUID.randomUUID().toString(),"root",check));links.add(new BuildingScene.Link(UUID.randomUUID().toString(),check,phase.id()));
        }
        // Preserve the actual one-cell entry card. With no selected variant the cloned original
        // world supplies the ship, exactly as in the user's setup; don't invent a full base card.
        var cfg=new BuildingScene.Config(id,"QA actual ship + four saved cards",dimension,source.box(),0,phases,new BuildingScene.Flow(checks,links),source.empty());
        var result=new BuildingScene.Recording(cfg,input.original(),input.base(),input.states(),input.initialized());
        var names=new HashSet<String>();var cards=new LinkedHashMap<String,Map<String,BuildingScene.Cell>>();cards.put("original",input.original());cards.putAll(input.states());
        for(var entry:cards.entrySet()){
            long solid=entry.getValue().values().stream().filter(cell->!cell.block().equals("minecraft:air")).count();
            entry.getValue().values().forEach(cell->names.add(cell.block()));
            RealityMod.LOGGER.info("SHIP_FIXTURE_CARD name={} recorded_cells={} non_air={}",entry.getKey(),entry.getValue().size(),solid);
        }
        var missing=new TreeSet<String>();for(String state:names)try{BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(),state,false);}catch(Exception error){missing.add(state);}
        if(!missing.isEmpty())throw new IllegalStateException("Ship registry missing "+missing.size()+" states: "+missing.stream().limit(12).toList());
        RealityMod.LOGGER.info("SHIP_FIXTURE_READY box={} volume={} palette={} source_revision=7602 originals_preserved=true test_dimension={}",box,box.volume(),names.size(),dimension);
        return result;
    }
}
