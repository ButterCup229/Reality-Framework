package com.reality.common.creator.content;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.trigger.CanvasItemProgram;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class BlockInstanceOverrideStoreTest {
    @TempDir Path data;
    private BlockInstanceOverrideStore.Locator locator(){return new BlockInstanceOverrideStore.Locator(UUID.randomUUID(),"minecraft:overworld",37,UUID.randomUUID(),UUID.randomUUID());}
    private BlockBlueprint flow(UUID id){var node=UUID.randomUUID();return new BlockBlueprint(id,new CanvasItemProgram(List.of(new CanvasItemProgram.Node(node,"方块","minecraft:stone",null,true,List.of(),0,List.of()))),Map.of(node,BlockBlueprint.Properties.defaults()),Map.of());}
    private VisualAssetReference texture(int number,int width,int height){
        String hash=String.format(java.util.Locale.ROOT,"%064x",number);
        return new VisualAssetReference(VisualAssetReference.BLOCK_TEXTURE,"reality:external/"+"b".repeat(64)+"/"+hash+".png",hash,width,height);
    }
    private BlockBlueprint textured(UUID id,List<VisualAssetReference> textures){
        var nodes=new ArrayList<CanvasItemProgram.Node>();
        for(int i=0;i<textures.size();i++)nodes.add(new CanvasItemProgram.Node(UUID.randomUUID(),"贴图方块 "+i,"minecraft:stone",null,true,List.of(),0,
                i+1<textures.size()?List.of(new CanvasItemProgram.Edge(i+1,true)):List.of(),null,null,null,textures.get(i)));
        return new BlockBlueprint(id,new CanvasItemProgram(nodes),Map.of(),Map.of());
    }
    @Test void savedUnloadedOverridesCountTowardSharedTextureCapacityAndRestorePreflightIsPure()throws Exception{
        var store=new BlockInstanceOverrideStore(data);var first=locator();var second=locator();
        var images=java.util.stream.IntStream.range(0,128).mapToObj(i->texture(i,1,1)).toList();
        store.replace(first,0,textured(first.flow(),images));
        store.replace(second,0,textured(second.flow(),List.of(images.getFirst())));
        // A newly loaded store has no gameplay tracking information at all; all disk entries
        // must still take part in creator capacity checks.
        var reloaded=new BlockInstanceOverrideStore(data);assertEquals(Set.copyOf(images),reloaded.visualAssets());
        assertEquals(Set.copyOf(images),reloaded.visualAssetsAfter(second.instance(),null));
        assertEquals(Set.of(images.getFirst()),reloaded.visualAssetsAfter(first.instance(),null));
        var file=data.resolve("block-instance-overrides").resolve(second.instance()+".json");String before=Files.readString(file);
        var oneMore=textured(second.flow(),List.of(texture(128,1,1)));
        assertThrows(IllegalArgumentException.class,()->reloaded.validateReplace(second,1,oneMore));
        assertThrows(IllegalArgumentException.class,()->reloaded.replace(second,1,oneMore));
        assertEquals(before,Files.readString(file));assertEquals(1,reloaded.revision(second));assertEquals(0,reloaded.writes());
        assertEquals(Set.copyOf(images),reloaded.visualAssets());
        reloaded.replace(first,1,null);assertEquals(Set.of(images.getFirst()),reloaded.visualAssets());
        assertEquals(2,reloaded.replace(second,1,oneMore).revision());assertEquals(Set.of(texture(128,1,1)),reloaded.visualAssets());
    }
    @Test void pixelBudgetAndConflictingDimensionsFailBeforeWriteButReplacementExcludesOldAssets()throws Exception{
        var store=new BlockInstanceOverrideStore(data);var first=locator();var second=locator();var full=texture(1,4096,4096);
        store.replace(first,0,textured(first.flow(),List.of(full)));store.replace(second,0,flow(second.flow()));
        var file=data.resolve("block-instance-overrides").resolve(second.instance()+".json");String before=Files.readString(file);long writes=store.writes();
        var extra=textured(second.flow(),List.of(texture(2,1,1)));var mismatch=textured(second.flow(),List.of(texture(1,4096,4095)));
        assertTrue(assertThrows(IllegalArgumentException.class,()->store.replace(second,1,extra)).getMessage().contains("累计解码像素"));
        assertTrue(assertThrows(IllegalArgumentException.class,()->store.replace(second,1,mismatch)).getMessage().contains("尺寸不一致"));
        assertEquals(before,Files.readString(file));assertEquals(1,store.revision(second));assertEquals(writes,store.writes());
        var replacement=textured(first.flow(),List.of(texture(3,4096,4096)));
        assertDoesNotThrow(()->store.validateReplace(first,1,replacement));assertEquals(Set.of(full),store.visualAssets());
        assertEquals(Set.of(texture(3,4096,4096)),store.visualAssetsAfter(first.instance(),replacement));
        store.replace(first,1,replacement);assertEquals(Set.of(texture(3,4096,4096)),new BlockInstanceOverrideStore(data).visualAssets());
    }
    @Test void persistsFullFlowAndRestoreTombstoneRejectsStaleAndWrongIdentity()throws Exception{
        var store=new BlockInstanceOverrideStore(data);var locator=locator();var flow=flow(locator.flow());
        var saved=store.replace(locator,0,flow);assertEquals(flow,saved.definition());assertEquals(1,saved.revision());
        var reloaded=new BlockInstanceOverrideStore(data);assertEquals(saved,reloaded.find(locator).orElseThrow());
        assertThrows(IllegalStateException.class,()->reloaded.replace(locator,0,flow));
        var restore=reloaded.replace(locator,1,null);assertFalse(restore.overridden());assertEquals(2,restore.revision());
        assertThrows(IllegalStateException.class,()->reloaded.replace(locator,0,flow));assertThrows(IllegalStateException.class,()->reloaded.replace(locator,1,flow));
        var moved=new BlockInstanceOverrideStore.Locator(locator.instance(),locator.dimension(),38,locator.item(),locator.flow());assertThrows(IllegalStateException.class,()->reloaded.find(moved));
        assertThrows(IllegalArgumentException.class,()->reloaded.replace(locator,2,flow(UUID.randomUUID())));
        assertEquals(restore,new BlockInstanceOverrideStore(data).find(locator).orElseThrow());
    }
    @Test void repeatedResolutionNeverReadsOrWritesDiskAgain()throws Exception{
        var store=new BlockInstanceOverrideStore(data);var locator=locator();var saved=store.replace(locator,0,flow(locator.flow()));
        var file=data.resolve("block-instance-overrides").resolve(locator.instance()+".json");Files.move(file,file.resolveSibling("offline-test.backup"));
        for(int i=0;i<10000;i++)assertSame(saved,store.find(locator).orElseThrow());assertEquals(1,store.writes());
    }
    @Test void preflightChecksIdentityRevisionAndTargetWithoutCreatingOrChangingData()throws Exception{
        var store=new BlockInstanceOverrideStore(data);var target=locator();var definition=flow(target.flow());
        var prepared=store.validateReplace(target,0,definition);assertEquals(1,prepared.revision());assertEquals(0,store.size());assertEquals(0,store.writes());
        assertFalse(Files.exists(data.resolve("block-instance-overrides")),"preflight must not create storage");
        var destination=data.resolve("block-instance-overrides").resolve(target.instance()+".json");Files.createDirectories(destination);
        assertThrows(java.io.IOException.class,()->store.validateReplace(target,0,definition));assertEquals(0,store.size());Files.delete(destination);
        store.replace(target,0,definition);assertThrows(IllegalStateException.class,()->store.validateReplace(target,0,definition));assertEquals(1,store.writes());
        var restored=store.validateReplace(target,1,null);assertEquals(2,restored.revision());assertTrue(store.find(target).orElseThrow().overridden(),"restore preflight is not a write");
    }
    @Test void corruptOrWrongLocationDataFailsClosedWithoutRewritingOriginal()throws Exception{
        var store=new BlockInstanceOverrideStore(data);var locator=locator();store.replace(locator,0,flow(locator.flow()));
        var file=data.resolve("block-instance-overrides").resolve(locator.instance()+".json");Files.writeString(file,"broken");
        assertThrows(java.io.IOException.class,()->new BlockInstanceOverrideStore(data));assertEquals("broken",Files.readString(file));
    }
    @Test void redirectedParentIsRejectedBeforeCreatingEitherStoreDirectory()throws Exception{
        var outside=Files.createDirectories(data.resolve("outside"));var link=data.resolve("redirect");
        try{Files.createSymbolicLink(link,outside);}catch(java.io.IOException|UnsupportedOperationException|SecurityException unavailable){org.junit.jupiter.api.Assumptions.assumeTrue(false,"Host cannot create symbolic link: "+unavailable.getMessage());}
        var through=link.resolve("missing-data");
        assertThrows(java.io.IOException.class,()->new BlockInstanceOverrideStore(through));assertThrows(java.io.IOException.class,()->new BlockAuthoringSourceStore(through));
        assertFalse(Files.exists(outside.resolve("missing-data")),"rejected path creates no redirected child");
    }
}
