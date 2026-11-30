package com.warehousesale.pos;
import javafx.application.Application;
/** Plain Java entry point used by packaged launchers. */
public final class PosLauncher {
    private PosLauncher() { }
    public static void main(String[] args) { Application.launch(PosApplication.class,args); }
}
