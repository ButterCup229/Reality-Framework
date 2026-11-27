package com.reality.common.script.javascript;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Extracts only a trusted application resource, into a private, content-addressed directory. */
public final class WorkerBundleInstaller {
    private WorkerBundleInstaller() {}
    public static WorkerDistribution install(Path directory, InputStream bundledZip, String trustedManifestHash) throws IOException {
        if(trustedManifestHash==null||!trustedManifestHash.matches("[0-9a-f]{64}"))throw new IOException("TRUSTED_MANIFEST_HASH_REQUIRED");
        Path root=createPrivateRoot(directory);
        Path installed=root.resolve("runtime-"+trustedManifestHash);
        if(Files.exists(installed,LinkOption.NOFOLLOW_LINKS)){
            if(Files.isSymbolicLink(installed)||!installed.toRealPath().getParent().equals(root))throw new IOException("RUNTIME_DIRECTORY_REDIRECTED");
            return WorkerDistribution.load(installed,trustedManifestHash);
        }
        Path staging=Files.createTempDirectory(root,".install-");
        try {
            long total=0;int entries=0;var names=new HashSet<String>();
            try(var zip=new ZipInputStream(Objects.requireNonNull(bundledZip))){
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){
                    String name=entry.getName();
                    if(++entries>4096||name.length()>256||name.contains("\\")||name.contains(":")||name.startsWith("/")||!names.add(name.toLowerCase(Locale.ROOT)))throw new IOException("INVALID_RUNTIME_ZIP_ENTRY");
                    Path target=staging.resolve(name).normalize();
                    if(!target.startsWith(staging)||target.equals(staging)||Arrays.asList(name.split("/")).contains(".."))throw new IOException("RUNTIME_ZIP_PATH_ESCAPE");
                    if(entry.isDirectory()){Files.createDirectories(target);continue;}
                    Files.createDirectories(target.getParent());long fileSize=0;
                    try(var output=Files.newOutputStream(target,StandardOpenOption.CREATE_NEW)){
                        byte[] buffer=new byte[16384];for(int count;(count=zip.read(buffer))!=-1;){
                            total+=count;fileSize+=count;if(total>384L*1024*1024||fileSize>128L*1024*1024)throw new IOException("RUNTIME_ZIP_SIZE_LIMIT");output.write(buffer,0,count);
                        }
                    }
                }
            }
            WorkerDistribution.load(staging,trustedManifestHash);
            publish(staging, installed);
            return WorkerDistribution.load(installed,trustedManifestHash);
        } finally {
            // Only this invocation's newly created staging directory is disposable, never an installed runtime.
            if(staging.getParent().equals(root)&&staging.getFileName().toString().startsWith(".install-")&&Files.exists(staging,LinkOption.NOFOLLOW_LINKS)){
                try(var paths=Files.walk(staging)){for(Path path:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(path);}
            }
        }
    }
    // Sessions may publish the same immutable archive. Windows scanners can also
    // briefly hold a newly verified jar. The caller verifies the winning directory.
    private static void publish(Path staging, Path installed) throws IOException {
        for (int attempt = 0;; attempt++) {
            try {
                try { Files.move(staging, installed, StandardCopyOption.ATOMIC_MOVE); }
                catch (AtomicMoveNotSupportedException e) { Files.move(staging, installed); }
                return;
            } catch (FileSystemException busy) {
                if (Files.exists(installed, LinkOption.NOFOLLOW_LINKS)) {
                    verifyDirectory(installed);
                    return;
                }
                if (!(busy instanceof AccessDeniedException) || attempt >= 5) throw busy;
                try { Thread.sleep(25L << attempt); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new InterruptedIOException("Interrupted while installing script helper");
                }
            }
        }
    }
    private static Path createPrivateRoot(Path directory) throws IOException {
        Path requested=directory.toAbsolutePath().normalize(),cursor=requested.getRoot();
        if(cursor==null)throw new IOException("RUNTIME_ROOT_REQUIRED");
        verifyDirectory(cursor);
        // Inspect each existing ancestor before creating anything below it. createDirectories first
        // would already write through a junction before a later toRealPath check rejected it.
        for(Path part:requested){
            cursor=cursor.resolve(part);
            if(!Files.exists(cursor,LinkOption.NOFOLLOW_LINKS))Files.createDirectory(cursor);
            verifyDirectory(cursor);
        }
        return requested;
    }
    private static void verifyDirectory(Path path) throws IOException {
        if(Files.isSymbolicLink(path)||!Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS)||!path.toRealPath().equals(path))
            throw new IOException("RUNTIME_ROOT_REDIRECTED");
    }
}
