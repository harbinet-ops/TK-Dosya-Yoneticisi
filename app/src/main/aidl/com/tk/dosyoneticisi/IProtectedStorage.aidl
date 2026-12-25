package com.tk.dosyoneticisi;
interface IProtectedStorage {
    String runOperation(String operation, String root, String path, String other) = 1;
    void destroy() = 16777114;
}
