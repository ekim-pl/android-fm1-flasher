import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import pl.ekim.fm1_flasher.*;

class CheckPlan {
    public static void main(String[] args) throws Exception {
        byte[] before = Files.readAllBytes(Path.of(args[0]));
        byte[] source = Files.readAllBytes(Path.of(args[1]));
        var device = new DeviceDiagnostics(Long.decode(args[2]), 0x980F, before.length, args[3], null, "ROM", null, 0);
        var planner = FlashWritePlan.Companion;
        var hash = FirmwarePackage.Companion.sha256(source);
        var board = RomBoard.Companion.detect(before, device.getChipKey(), device.getFlashId());
        if (!board.getCertain() || board.getBoard() != RomBoard.FM1) throw new IllegalArgumentException("Uncertain FM-1");
        FlashWritePlan plan;
        try {
            plan = switch (args[4]) {
                case "boot" -> planner.bootloader(before, device, source, hash, null);
                case "restore" -> planner.fullRestore(before, device, source, hash, device, false, null);
                default -> planner.create(FlashOperation.FIRMWARE, before, device, source, hash, null, null);
            };
        } catch (IllegalArgumentException ex) {
            if (args[4].equals("baudgirl-fm1-va") && ex.getMessage().contains("PRCT outside flash.bin")) {
                System.out.println("Expected refusal: " + ex.getMessage());
                return;
            }
            throw ex;
        }
        if (args[4].equals("baudgirl-fm1-va")) throw new IllegalStateException("Expected PRCT refusal");
        byte[] after = plan.targetImage();
        if (!Arrays.equals(before, 0xff000, before.length, after, 0xff000, after.length))
            throw new IllegalStateException("Factory data would change");
        if (args[4].equals("restore") && !Arrays.equals(after, source))
            throw new IllegalStateException("Incomplete restore");
        System.out.printf("%s -> %s, %d changed sectors, layout change: %s%n",
                board.getFirmware(), args[4], plan.getChangedSectors().size(), plan.getLayoutChanges());
        for (var range : plan.getAllowedRanges())
            System.out.printf("0x%05X-0x%05X%n", range.getFirst(), range.getLast());
        if (args.length == 6) {
            byte[] later = Files.readAllBytes(Path.of(args[5]));
            boolean changed = false;
            for (int at = 0; at < after.length; at += 4096) {
                if (Arrays.equals(after, at, at + 4096, later, at, at + 4096)) continue;
                changed = true;
                String area = at < 0x4000 ? "boot" : at >= 0xff000 ? "factory" : "outside plan";
                for (var range : plan.getAllowedRanges()) {
                    if (range.contains(at) && area.equals("outside plan")) area = "inside plan";
                }
                System.out.printf("Post-restart difference 0x%05X (%s)%n", at, area);
            }
            if (changed) throw new IllegalStateException("Later snapshot differs. Inspect the listed sectors.");
            System.out.println("Full snapshot matches.");
        }
    }
}
