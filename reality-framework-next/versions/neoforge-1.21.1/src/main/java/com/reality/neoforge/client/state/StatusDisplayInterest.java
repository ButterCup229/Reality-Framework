package com.reality.neoforge.client.state;

import java.util.List;

/** Pure client interest policy; connection/world identities never leave the client. */
final class StatusDisplayInterest {
    record Transition(boolean clearSnapshot,List<Boolean> requests) {}
    private static final Transition KEEP=new Transition(false,List.of()),CLEAR=new Transition(true,List.of()),START=new Transition(true,List.of(true)),STOP=new Transition(true,List.of(false)),RESTART=new Transition(true,List.of(false,true));
    private Object connection,level;
    private boolean subscribed,pendingStop;

    Transition update(Object nextConnection,Object nextLevel,boolean hasPlayer,boolean hudVisible,boolean detailsOpen){
        boolean changed=connection!=nextConnection||level!=nextLevel;
        boolean wanted=nextConnection!=null&&nextLevel!=null&&hasPlayer&&(hudVisible||detailsOpen);
        boolean stop=false,start=false;
        if(subscribed&&(!wanted||changed)){subscribed=false;pendingStop=true;}
        // Reset the server's sent-snapshot baseline before entering another world,
        // even when A -> B -> A happens between its five-tick snapshot checks.
        if(pendingStop&&nextConnection!=null){stop=true;pendingStop=false;}
        if(wanted&&!subscribed){start=true;subscribed=true;}
        connection=nextConnection;level=nextLevel;
        return stop?(start?RESTART:STOP):start?START:changed||!wanted?CLEAR:KEEP;
    }
    boolean activeFor(Object currentConnection,Object currentLevel){
        return subscribed&&connection==currentConnection&&level==currentLevel;
    }
    void clear(){connection=null;level=null;subscribed=false;pendingStop=false;}
}
