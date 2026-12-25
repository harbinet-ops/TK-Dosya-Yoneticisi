package com.tk.dosyoneticisi;

/** Shizuku user service; operations use shell/root identity after explicit permission. */
public final class ProtectedStorageService extends IProtectedStorage.Stub {
    public ProtectedStorageService() {}
    @Override public String runOperation(String operation,String root,String path,String other) {
        try { return ProtectedCommands.local(ProtectedCommands.command(operation,root,path,other),false); }
        catch(Exception e) { throw new IllegalStateException(e.getMessage()); }
    }
    @Override public void destroy() { System.exit(0); }
}
