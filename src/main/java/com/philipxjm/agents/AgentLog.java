package com.philipxjm.agents;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/** The mod's own log, logs/gtnhagents.log: what the agents did and what went wrong, apart from the server's log. */
final class AgentLog {

    private static PrintWriter out;

    private AgentLog() {}

    static synchronized void open() {
        if (out != null) return;
        try {
            File dir = new File("logs");
            dir.mkdirs();
            out = new PrintWriter(new FileWriter(new File(dir, "gtnhagents.log"), true), true);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    static synchronized void info(String line) {
        if (out == null) open();
        if (out != null) out.println(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(new Date()) + " " + line);
    }

    static synchronized void error(String line, Throwable t) {
        info("ERROR " + line + ": " + t);
        if (out != null) t.printStackTrace(out);
    }
}
