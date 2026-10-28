package com.reality.common.creator.editor;

import com.google.gson.*;
import com.reality.core.creator.graph.CardGraph;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;

/** One bounded, version-checked catalog. Unknown/bad data is never replaced with an empty catalog. */
public final class CreatorWorkspaceStore {
    public static final Gson JSON=new GsonBuilder().setPrettyPrinting().create();
    public record Catalog(int format,long revision,List<CardGraph> graphs,Set<String> automaticPlayers) {
        public Catalog {
            if((format!=1&&format!=2)||revision<0||graphs.size()>128||automaticPlayers.size()>1024) throw new IllegalArgumentException("工作台数据版本/容量无效");
            graphs=List.copyOf(graphs); automaticPlayers=Set.copyOf(automaticPlayers);
            Set<UUID> ids=new HashSet<>(); for(var g:graphs) if(!ids.add(g.id())) throw new IllegalArgumentException("重复图身份");
            automaticPlayers.forEach(VariableId::parse);
        }
        public static Catalog empty() { return new Catalog(2,0,List.of(),Set.of()); }
    }
    private final Path root,file;
    private Catalog catalog=Catalog.empty();
    public CreatorWorkspaceStore(Path data) throws IOException {
        root=data.toAbsolutePath().normalize(); file=root.resolve("creator-workspace.json");
        safe(file);
        if(Files.exists(file)) {
            if(Files.size(file)>1_000_000) throw new IOException("工作台文件过大，保留原件");
            try { catalog=Objects.requireNonNull(JSON.fromJson(Files.readString(file),Catalog.class)); for(var g:catalog.graphs) g.ordered(); }
            catch(RuntimeException e) { throw new IOException("工作台数据不可读，禁止覆盖",e); }
        }
    }
    public Catalog catalog() { return catalog; }
    public void replace(long expected,List<CardGraph> graphs,Set<String> automatic,
                        Function<VariableId,Optional<VariableDefinition>> definitions) throws IOException {
        if(expected!=catalog.revision) throw new IllegalStateException("其它创作者已修改，请刷新后重试");
        graphs.forEach(g->g.validate(definitions));
        for(String id:automatic) {
            var definition=definitions.apply(VariableId.parse(id)).orElseThrow(()->new IllegalArgumentException("自动给予的数值不存在"));
            if(definition.domain()!=com.reality.core.variable.VariableDomain.PLAYER)
                throw new IllegalArgumentException("自动给予全体玩家只能选择玩家分区的数值");
        }
        Catalog next=new Catalog(2,Math.addExact(expected,1),graphs,automatic);
        String json=JSON.toJson(next);
        if(json.getBytes(StandardCharsets.UTF_8).length>1_000_000) throw new IllegalArgumentException("工作台目录超过安全容量");
        Path tmp=root.resolve("creator-workspace.json.tmp"); safe(file);safe(tmp); Files.createDirectories(root);
        if(catalog.format()==1&&Files.exists(file)){
            Path backup=Files.createTempFile(root,"creator-workspace-v1-",".backup");
            Files.copy(file,backup,StandardCopyOption.REPLACE_EXISTING);
        }
        try {
            Files.writeString(tmp,json,StandardCharsets.UTF_8);
            try { Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING); }
            catalog=next;
        } finally { Files.deleteIfExists(tmp); }
    }
    private void safe(Path path) throws IOException {
        new com.reality.common.path.DefaultRealityPathService().validatePathSafety(path,root,null);
    }
}
