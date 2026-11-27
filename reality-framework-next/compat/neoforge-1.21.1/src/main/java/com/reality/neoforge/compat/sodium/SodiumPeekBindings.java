package com.reality.neoforge.compat.sodium;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Reflective access used by the optional Sodium peek renderer. Cached by declaring type and signature. */
final class SodiumPeekBindings {
    private SodiumPeekBindings() {}
    static final Class<?>[] NONE = {};
    private static final Map<String,Class<?>> CLASSES=new ConcurrentHashMap<>();
    private static final Map<List<?>,Method> METHODS=new ConcurrentHashMap<>();
    static Class<?> c(String suffix){return CLASSES.computeIfAbsent(suffix,key->{try{return Class.forName("net.caffeinemc.mods.sodium.client."+key);}catch(ClassNotFoundException e){throw new IllegalStateException(e);}});}
    static Object create(String suffix,Class<?>[] types,Object...args){try{return c(suffix).getConstructor(types).newInstance(args);}catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium constructor: "+suffix,e);}}
    static Object field(Object owner,String name){try{return (owner instanceof Class<?> type?type:owner.getClass()).getField(name).get(owner instanceof Class<?>?null:owner);}catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium field: "+name,e);}}
    static Object privateField(Object owner,String name)throws ReflectiveOperationException{
        var field=owner.getClass().getDeclaredField(name);field.setAccessible(true);return Objects.requireNonNull(field.get(owner));
    }
    static Object call(Object owner,String name){return call(owner,owner.getClass(),name,NONE);}
    static Object call(Object owner,String name,Class<?>[] types,Object...args){return call(owner,owner.getClass(),name,types,args);}
    static Object call(Object owner,Class<?> type,String name,Class<?>[] types,Object...args){
        try {
            var key=List.of(type,name,List.of(types));
            var method=METHODS.computeIfAbsent(key,k->{try{return type.getMethod(name,types);}catch(NoSuchMethodException e){throw new IllegalStateException(e);}});
            return method.invoke(owner,args);
        }catch(ReflectiveOperationException e){throw new IllegalStateException("Sodium method: "+name,e);}
    }
}
