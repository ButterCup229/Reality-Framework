package com.reality.neoforge.creator.building;

import net.minecraft.core.SectionPos;

/** Presentation preference only; never changes overlap ownership or world contents. */
public enum BuildingUpdateOrder implements net.neoforged.neoforge.common.TranslatableEnum {
    NEAR_FIRST, FAR_FIRST, TOP_DOWN, BOTTOM_UP;

    @Override public net.minecraft.network.chat.Component getTranslatedName(){
        return net.minecraft.network.chat.Component.translatable("reality.configuration.buildingUpdateOrder."+name());
    }

    /** Upward/radial changes keep adjacent levels of a column together inside
     * a 32-block band before feeding native lighting. Downward changes retain
     * their fine height frontier. The radial workflows keep column continuity
     * while following a moving observer. Final meshes always use compare().
     * Layer priority and explicit edits are applied by the caller before this. */
    public int compareApplication(SectionPos a,SectionPos b,double x,double y,double z){
        if(this==TOP_DOWN)return compare(a,b,x,y,z);
        long first=band(a,x,y,z),second=band(b,x,y,z);
        int result=this==TOP_DOWN||this==FAR_FIRST?Long.compare(second,first):Long.compare(first,second);
        if(result==0){
            double ad=horizontalDistance(a,x,z),bd=horizontalDistance(b,x,z);
            result=this==FAR_FIRST?Double.compare(bd,ad):Double.compare(ad,bd);
        }
        if(result==0)result=Integer.compare(a.x(),b.x());
        if(result==0)result=Integer.compare(a.z(),b.z());
        // Near/far bands shade from above while preserving the radial frontier;
        // the explicitly upward workflow retains bottom-up column progression.
        if(result==0)result=this==BOTTOM_UP?Integer.compare(a.y(),b.y()):Integer.compare(b.y(),a.y());
        return result;
    }
    /** Immutable key for one scheduling pass, not a cache across camera positions.
     * Computing distance/bands once avoids doing sqrt and rank lookups at every
     * comparison. Keep compareApplication as the direct semantic reference. */
    public ApplicationKey applicationKey(SectionPos section,double x,double y,double z){
        if(this==TOP_DOWN)return new ApplicationKey(-section.y(),distance(section,x,y,z),section.asLong(),0,0);
        long band=band(section,x,y,z);
        double horizontal=horizontalDistance(section,x,z);
        return new ApplicationKey(this==FAR_FIRST?-band:band,this==FAR_FIRST?-horizontal:horizontal,
                section.x(),section.z(),this==BOTTOM_UP?section.y():-section.y());
    }
    /** Radial bands benefit from cached sqrt. Vertical fronts keep their cheaper
     * direct height comparison instead of allocating a key for every descriptor. */
    public boolean usesApplicationKeys(){return this==NEAR_FIRST||this==FAR_FIRST;}
    public record ApplicationKey(long band,double distance,long column,int z,int height) implements Comparable<ApplicationKey>{
        @Override public int compareTo(ApplicationKey other){
            int result=Long.compare(band,other.band);
            if(result==0)result=Double.compare(distance,other.distance);
            if(result==0)result=Long.compare(column,other.column);
            if(result==0)result=Integer.compare(z,other.z);
            return result==0?Integer.compare(height,other.height):result;
        }
    }
    private long band(SectionPos section,double x,double y,double z){
        return this==TOP_DOWN||this==BOTTOM_UP?section.y()>>1:(long)Math.floor(Math.sqrt(distance(section,x,y,z))/32d);
    }
    private static double horizontalDistance(SectionPos section,double x,double z){
        double dx=section.x()*16d+8-x,dz=section.z()*16d+8-z;return dx*dx+dz*dz;
    }
    public int compare(SectionPos a,SectionPos b,double x,double y,double z){
        // Keep the direct path lazy: vertical comparisons often need no distance.
        int result=switch(this){
            case TOP_DOWN -> Integer.compare(b.y(),a.y());
            case BOTTOM_UP -> Integer.compare(a.y(),b.y());
            case NEAR_FIRST -> Double.compare(distance(a,x,y,z),distance(b,x,y,z));
            case FAR_FIRST -> Double.compare(distance(b,x,y,z),distance(a,x,y,z));
        };
        if(result==0)result=Double.compare(distance(a,x,y,z),distance(b,x,y,z));
        return result==0?Long.compare(a.asLong(),b.asLong()):result;
    }
    /** Distances must be measured from the same camera snapshot for this pass. */
    public int compareDistances(SectionPos a,double ad,SectionPos b,double bd){
        int result=switch(this){
            case TOP_DOWN -> Integer.compare(b.y(),a.y());
            case BOTTOM_UP -> Integer.compare(a.y(),b.y());
            case NEAR_FIRST -> Double.compare(ad,bd);
            case FAR_FIRST -> Double.compare(bd,ad);
        };
        if(result==0)result=Double.compare(ad,bd);
        return result==0?Long.compare(a.asLong(),b.asLong()):result;
    }
    private static double distance(SectionPos s,double x,double y,double z){
        double dx=s.x()*16d+8-x,dy=s.y()*16d+8-y,dz=s.z()*16d+8-z;
        return dx*dx+dy*dy+dz*dz;
    }
}
