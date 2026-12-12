import pl.ekim.fm1_flasher.Protocol;
class Fm1MidiIdentity {
    public static void main(String[] args) {
        Protocol p = Protocol.INSTANCE;
        System.out.println("MIDI identity: "+p.identity(p.hex(args[0])));
    }
}
