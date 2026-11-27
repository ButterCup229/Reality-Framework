package com.reality.common.creator.content;

import com.google.gson.Gson;
import com.reality.common.storage.SafeFileWriter;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Application state is independent of both authoring drafts and physical instance data. */
public final class ContentApplicationStore {
    public record Entry(UUID id,String board,String kind,String name,boolean applied,boolean enabled,long generation){
        public Entry(UUID id,String board,String kind,String name,boolean applied,boolean enabled){this(id,board,kind,name,applied,enabled,0);}
        public Entry{Objects.requireNonNull(id);UUID.fromString(board);if(!Set.of("item","entity").contains(kind)||name==null||name.length()>512||!applied&&enabled||generation<0)throw new IllegalArgumentException("内容应用状态无效");}
    }
    private record Document(int format,long revision,List<Entry> entries){}
    private static final Gson JSON=new Gson();
    private final Path root,file;
    private Document current=new Document(1,0,List.of());
    private Map<UUID,Entry> index=Map.of();
    public ContentApplicationStore(Path data)throws IOException{
        root=data.toAbsolutePath().normalize();file=root.resolve("content-applications.json");com.reality.common.path.SafePathAncestors.validateRealAncestors(file);
        if(Files.exists(file)){if(Files.size(file)>1_000_000)throw new IOException("内容应用目录过大，原文件保留");try{current=JSON.fromJson(Files.readString(file),Document.class);validate(current);}catch(RuntimeException e){throw new IOException("内容应用目录损坏，原文件保留",e);}}
        reindex();
    }
    public long revision(){return current.revision();}
    public List<Entry> entries(){return current.entries();}
    public Optional<Entry> find(UUID id){return Optional.ofNullable(index.get(id));}
    private void reindex(){var next=new HashMap<UUID,Entry>();current.entries().forEach(e->next.put(e.id(),e));index=Map.copyOf(next);}
    // 缺记录时的 true 用于兼容尚未进入应用目录的旧内容；这不是编辑权限判断，也不代表草稿已发布。
    public boolean active(UUID id){return find(id).map(e->e.applied()&&e.enabled()).orElse(true);}
    public Set<UUID> inactive(){var ids=new HashSet<UUID>();for(var row:current.entries())if(!row.applied()||!row.enabled())ids.add(row.id());return Set.copyOf(ids);}
    // 停用推进代际，使旧异步结果不能在重新启用后冒充当前结果；草稿和实物数据不在本表中。
    // 先完整写盘再替换 current／index，写入失败时内存不能先表现成应用成功。
    public void put(Entry entry)throws IOException{
        putAll(List.of(entry));
    }
    /** One durable replacement for a board's content switches; a failed write changes none of them. */
    public void putAll(Collection<Entry> updates)throws IOException{
        if(updates.isEmpty())return;
        var rows=new LinkedHashMap<UUID,Entry>();current.entries().forEach(e->rows.put(e.id(),e));
        var seen=new HashSet<UUID>();
        for(var entry:updates){
            if(!seen.add(entry.id()))throw new IllegalArgumentException("重复应用身份");
            var old=index.get(entry.id());long generation=old==null?0:old.generation();
            if(old!=null&&old.enabled()&&!entry.enabled())generation=Math.addExact(generation,1);
            rows.put(entry.id(),new Entry(entry.id(),entry.board(),entry.kind(),entry.name(),entry.applied(),entry.enabled(),generation));
        }
        var next=new Document(1,Math.addExact(current.revision(),1),List.copyOf(rows.values()));validate(next);
        SafeFileWriter.writeUtf8(root,file,JSON.toJson(next));current=next;reindex();
    }
    private static void validate(Document doc){
        if(doc==null||doc.format()!=1||doc.revision()<0||doc.entries()==null||doc.entries().size()>512)throw new IllegalArgumentException("应用目录无效");
        var ids=new HashSet<UUID>();var boards=new HashSet<String>();for(var row:doc.entries())if(!ids.add(row.id())||!boards.add(row.board()))throw new IllegalArgumentException("重复应用身份");
    }
}
