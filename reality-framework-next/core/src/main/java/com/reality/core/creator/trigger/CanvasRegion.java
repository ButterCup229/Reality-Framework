package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import java.util.*;
/** Exact editor range semantics. Missing positions do not count as outside. */
public record CanvasRegion(String subject,String shape,String origin,String dimension,double minX,double minY,double minZ,double maxX,double maxY,double maxZ,double centerX,double centerY,double centerZ,double radius,List<Box> boxes,String boxMode){
    public CanvasRegion(String subject,String shape,String origin,String dimension,double minX,double minY,double minZ,double maxX,double maxY,double maxZ,double centerX,double centerY,double centerZ,double radius){this(subject,shape,origin,dimension,minX,minY,minZ,maxX,maxY,maxZ,centerX,centerY,centerZ,radius,null,null);}
    /** Extra two-point regions share the parent's subject and dimension. */
    public record Box(double minX,double minY,double minZ,double maxX,double maxY,double maxZ){
        public Box{finite(minX,minY,minZ,maxX,maxY,maxZ);}
        public boolean contains(Position p){return between(p.x(),minX,maxX)&&between(p.y(),minY,maxY)&&between(p.z(),minZ,maxZ);}
    }
    private static boolean between(double value, double a, double b) {
        // Integer endpoints identify whole block cells, including the far endpoint.
        // Comparing floored positions also handles negative coordinates without a +1 overflow.
        double position = a == Math.rint(a) && b == Math.rint(b) ? Math.floor(value) : value;
        return position >= Math.min(a, b) && position <= Math.max(a, b);
    }
    private static void finite(double... values){for(double n:values)if(!Double.isFinite(n))throw new IllegalArgumentException("范围坐标必须有限");}
    public record Position(double x,double y,double z,String dimension){public Position{if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))throw new IllegalArgumentException("Invalid position");Objects.requireNonNull(dimension);}}
    public CanvasRegion{
        if(!Set.of("actor","observer","target","self").contains(subject)||!Set.of("box","boxes","sphere","dimension").contains(shape)||!Set.of("fixed","actor","observer","target","self").contains(origin)||dimension==null||!dimension.matches("([a-z0-9_.-]+:[a-z0-9_./-]+|\\*)")||radius<0)throw new IllegalArgumentException("范围参数无效");
        finite(minX,minY,minZ,maxX,maxY,maxZ,centerX,centerY,centerZ,radius);
        if(shape.equals("sphere")&&origin.equals("fixed")&&dimension.equals("*"))throw new IllegalArgumentException("固定圆心需要指定维度");
        if(shape.equals("boxes")){
            if(boxes==null||boxes.isEmpty()||boxes.size()>127||boxMode==null||!Set.of("any","all","subtract").contains(boxMode))throw new IllegalArgumentException("组合范围需要 2–128 个两点区域及有效组合方式");
            boxes=List.copyOf(boxes);
        }else if(boxes!=null||boxMode!=null)throw new IllegalArgumentException("多个区域请使用组合范围类型，不能丢弃额外区域");
    }
    public Boolean contains(StudioDataInput.Context context){var p=context.position(subject);if(p==null)return null;if(!dimension.equals("*")&&!dimension.equals(p.dimension()))return false;if(shape.equals("dimension"))return true;
        if(shape.equals("box")||shape.equals("boxes")){
            boolean first=between(p.x(),minX,maxX)&&between(p.y(),minY,maxY)&&between(p.z(),minZ,maxZ);
            if(boxes==null)return first;
            return switch(boxMode){case "any"->first||boxes.stream().anyMatch(b->b.contains(p));case "all"->first&&boxes.stream().allMatch(b->b.contains(p));default->first&&boxes.stream().noneMatch(b->b.contains(p));};
        }
        var center=origin.equals("fixed")?new Position(centerX,centerY,centerZ,dimension):context.position(origin);if(center==null)return null;if(!center.dimension().equals(p.dimension()))return false;return Math.hypot(Math.hypot(p.x()-center.x(),p.y()-center.y()),p.z()-center.z())<=radius;
    }
    /** Keep old program signatures unchanged when composite regions are absent. */
    @Override public String toString(){return "CanvasRegion[subject="+subject+", shape="+shape+", origin="+origin+", dimension="+dimension+", minX="+minX+", minY="+minY+", minZ="+minZ+", maxX="+maxX+", maxY="+maxY+", maxZ="+maxZ+", centerX="+centerX+", centerY="+centerY+", centerZ="+centerZ+", radius="+radius+(boxes==null?"":", boxes="+boxes+", boxMode="+boxMode)+"]";}
}
