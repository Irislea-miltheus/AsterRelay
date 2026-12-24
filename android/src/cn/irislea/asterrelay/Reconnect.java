package cn.irislea.asterrelay;

// Scheduling lives on the Activity main thread. Explicit disconnect wins over retries.
final class Reconnect {
    String address="";
    private int retries;
    private boolean paused;
    boolean pending;
    boolean allowed(){return !paused&&!address.isEmpty();}
    boolean matches(String remote){return allowed()&&address.equalsIgnoreCase(remote);}
    void pause(){paused=true;pending=false;}
    void resume(){paused=pending=false;retries=0;}
    void success(String remote){address=remote;resume();}
    int nextDelay(){
        pending=allowed()&&retries<3;
        if(!pending)return -1;
        return 3<<retries++;
    }
}
