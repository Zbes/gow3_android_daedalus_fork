package ro.cobrabm.fexdroid;

final class KishiFrameTest {
    static String bits(int value,int width) {
        String data=Integer.toBinaryString(value);
        return "0".repeat(width-data.length())+data;
    }
    static String channel(int amplitude,int frequency) {
        return "1"+(bits(amplitude,6)+bits(frequency,7)).repeat(4)+"00";
    }
    static void check(byte[] report, String left,String right) {
        StringBuilder data=new StringBuilder();
        for (byte b:report) data.append(bits(b&255,8));
        String header=bits(2,8)+bits(19,8)+bits(0,8)+bits(1,8)+bits(14,8);
        assert data.toString().equals(header+bits(30,7)+left+right+"000") : data;
    }
    public static void main(String[] args) {
        KishiFrame encoder=new KishiFrame();
        String heavy=channel(37,10), light=channel(37,35);
        check(encoder.encode(255,255), heavy,light);
        check(encoder.encode(255,0), heavy,heavy);
        check(encoder.encode(0,255), light,light);
        check(encoder.encode(0,0),channel(0,35),channel(0,10));
        check(encoder.encode(255,128),heavy,channel(22,35));
        System.out.println("PASS: 20-byte Kishi HID report, two channels, zero, heavy, light, mixed");
    }
}
