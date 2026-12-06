package com.litebrawl.boot;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 根命令路由器：{@code /lbc bin ...} 归启动层（诊断、重同步），其余全部转给核心的
 * {@code RootCommand}。
 *
 * <p>为什么要夹一层：核心可能根本没起来（编译失败、依赖缺失），这时候仍然需要一个
 * 能打印诊断的命令；而核心起来之后，{@code /lbc help|status|reload|...} 又必须
 * 走核心自己的实现。这一层同时保证 {@code /lbc} 永远只有一个执行器。</p>
 */
final class LbcCommand implements TabExecutor {

    private final BootPlugin boot;

    LbcCommand(BootPlugin boot) {
        this.boot = boot;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && isOwn(args[0])) {
            return boot.handleBinCommand(sender, args);
        }
        TabExecutor core = boot.coreRootCommand();
        if (core == null) {
            boot.printDiagnosis(sender);
            return true;
        }
        return core.onCommand(sender, command, label, args);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> out = new ArrayList<>();
            for (String option : new String[]{"bin", "help", "status", "reload"}) {
                if (option.startsWith(prefix)) {
                    out.add(option);
                }
            }
            return out;
        }
        TabExecutor core = boot.coreRootCommand();
        return core == null ? List.of() : core.onTabComplete(sender, command, alias, args);
    }

    private static boolean isOwn(String arg) {
        String value = arg.toLowerCase(Locale.ROOT);
        return value.equals("bin") || value.equals("payload") || value.equals("diag");
    }
}
