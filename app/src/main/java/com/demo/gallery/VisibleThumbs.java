package com.demo.gallery;
import java.util.*;
import java.util.function.ToIntFunction;

/** UI-thread ownership. One bitmap per media, independent of LRU churn. */
final class VisibleThumbs<K,V> {
    static final int BUDGET=32<<20,HISTORY=6<<20;
    static int tier(float cols){return cols<8.66f?384:64;}
    final Map<K,V> current=new HashMap<>();
    final Set<K> seen=new HashSet<>();
    final LinkedHashMap<K,V> history=new LinkedHashMap<>(256,.75f,true);
    private final ToIntFunction<V> weight;
    int pinned,old;
    VisibleThumbs(ToIntFunction<V> weight){this.weight=weight;}
    void begin(){seen.clear();}
    V visit(K k){
        seen.add(k);V value=current.get(k);
        if(value==null){value=history.remove(k);if(value!=null){old-=weight.applyAsInt(value);put(k,value);}}
        return value;
    }
    void put(K k,V value){
        V prev=history.remove(k);if(prev!=null)old-=weight.applyAsInt(prev);
        if(seen.contains(k)){
            prev=current.put(k,value);if(prev!=null)pinned-=weight.applyAsInt(prev);
            pinned+=weight.applyAsInt(value);
        }else{history.put(k,value);old+=weight.applyAsInt(value);}
        trim();
    }
    void end(){
        Iterator<Map.Entry<K,V>> it=current.entrySet().iterator();
        while(it.hasNext()){
            Map.Entry<K,V> e=it.next();if(seen.contains(e.getKey()))continue;
            int n=weight.applyAsInt(e.getValue());pinned-=n;old+=n;history.put(e.getKey(),e.getValue());it.remove();
        }
        trim();
    }
    private void trim(){
        int cap=Math.max(0,Math.min(HISTORY,BUDGET-pinned));
        if(old<=cap)return;
        Iterator<V> it=history.values().iterator();while(old>cap&&it.hasNext()){old-=weight.applyAsInt(it.next());it.remove();}
    }
    void clear(){seen.clear();current.clear();history.clear();pinned=old=0;}
}
