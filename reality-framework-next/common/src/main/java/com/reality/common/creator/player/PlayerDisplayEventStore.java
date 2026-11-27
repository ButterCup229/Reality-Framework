package com.reality.common.creator.player;

import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.util.*;

/** Server-private accepted event outputs. Reads never create bindings or rewrite files. */
public final class PlayerDisplayEventStore {
    public record Entry(UUID target,UUID rule,long generation,String card,UUID pulse,long expiresAt,int priority,CanvasPlayerView.Display display){
        public Entry{Objects.requireNonNull(target);Objects.requireNonNull(rule);Objects.requireNonNull(pulse);Objects.requireNonNull(display);if(generation<0||expiresAt<0||card==null||card.isBlank()||card.length()>256)throw new IllegalArgumentException("事件显示记录无效");}
        public boolean active(long now){return expiresAt==0||expiresAt>now;}
        public CanvasPlayerView.Output output(){return new CanvasPlayerView.Output(display,priority,rule+"/"+card+"/"+pulse);}
    }
    public record Data(int format,List<Entry> entries){public Data{entries=List.copyOf(entries);if(format<1||format>2||entries.size()>16384||format<2&&entries.stream().anyMatch(e->e.display().skin()!=null&&e.display().skin().asset()!=null))throw new IllegalArgumentException("事件显示文件格式或容量无效");var ids=new HashSet<String>();var counts=new HashMap<UUID,Integer>();for(var e:entries)if(!ids.add(e.target()+"/"+e.rule()+"/"+e.card())||counts.merge(e.target(),1,Integer::sum)>64)throw new IllegalArgumentException("事件显示重复或单玩家超过 64 项");}}
    private final Path root,file;private List<Entry> entries=List.of();private Map<UUID,List<Entry>> byPlayer=Map.of();private long nextExpiry=Long.MAX_VALUE;
    private List<Entry> selectedTargets=List.of();
    public PlayerDisplayEventStore(Path root)throws IOException{this.root=root.toAbsolutePath().normalize();file=this.root.resolve("player-display-events.json");safe();if(Files.exists(file)){if(Files.size(file)>4_000_000)throw new IOException("事件显示文件过大，保留原件");try{entries=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(Files.readString(file),Data.class)).entries();}catch(RuntimeException e){throw new IOException("事件显示文件损坏，保留原件",e);}}index();}
    public List<Entry> player(UUID id){return byPlayer.getOrDefault(id,List.of());}
    /** Events with an explicit target selector can affect a player other than the one who triggered them. */
    public List<Entry> selectedTargets(){return selectedTargets;}
    public void discardExpired(long now)throws IOException{if(now>=nextExpiry)write(entries.stream().filter(e->e.active(now)).toList());}
    private void index(){var next=new HashMap<UUID,List<Entry>>();for(var e:entries)next.computeIfAbsent(e.target(),k->new ArrayList<>()).add(e);next.replaceAll((k,v)->List.copyOf(v));byPlayer=Map.copyOf(next);selectedTargets=entries.stream().filter(e->e.display().hideTarget()!=null).toList();nextExpiry=entries.stream().mapToLong(Entry::expiresAt).filter(v->v>0).min().orElse(Long.MAX_VALUE);}
    public void replace(UUID target,List<Entry> before,List<Entry> after)throws IOException{
        if(!player(target).equals(before)||after.stream().anyMatch(e->!e.target().equals(target)))throw new IllegalStateException("事件显示已变化，未覆盖新记录");
        var next=new ArrayList<>(entries);next.removeIf(e->e.target().equals(target));next.addAll(after);write(next);
    }
    public void retain(Map<UUID,ExternalRule> rules,long now)throws IOException{var next=entries.stream().filter(e->{var r=rules.get(e.rule());return e.active(now)&&r!=null&&r.enabled()&&r.generation()==e.generation();}).toList();if(!next.equals(entries))write(next);}
    public void retain(java.util.function.Predicate<Entry> valid)throws IOException{var next=entries.stream().filter(valid).toList();if(!next.equals(entries))write(next);}
    private void write(List<Entry> next)throws IOException{
        var data=new Data(2,next);byte[] bytes=com.reality.common.creator.schema.CreatorJson.JSON.toJson(data).getBytes(StandardCharsets.UTF_8);if(bytes.length>4_000_000)throw new IllegalArgumentException("事件显示记录超过 4 MB");
        safe();Files.createDirectories(root);var temporary=Files.createTempFile(root,"player-display-events-",".tmp");
        try{Files.write(temporary,bytes);try{Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException unsupported){Files.move(temporary,file,StandardCopyOption.REPLACE_EXISTING);}entries=data.entries();index();}finally{Files.deleteIfExists(temporary);}
    }
    private void safe()throws IOException{new com.reality.common.path.DefaultRealityPathService().validatePathSafety(file,root,null);if(Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)))throw new IOException("事件显示路径不是普通文件，保留原件");}
}
