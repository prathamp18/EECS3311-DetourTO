package ca.yorku.eecs3311.detourto;

import ca.yorku.eecs3311.detourto.presentation.DetourCli;

/** Entry point for {@code java -jar target/detourto.jar ...}; the commands live in DetourCli. */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--eval-session")) {
            // KUMA evaluation: JSON lines on stdin/stdout, no GUI or menus
            System.exit(ca.yorku.eecs3311.detourto.eval.EvalSession.runStdio());
        }
        System.exit(DetourCli.execute(args));
    }
}
