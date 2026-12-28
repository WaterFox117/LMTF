import app.listentogether.core.plugin.AudioProcessor;
import app.listentogether.core.plugin.LmtfPlugin;
import app.listentogether.core.plugin.PluginContext;

/**
 * 最小插件示例：把 PCM 音量减半，并打印一次日志。
 *
 * 编译（在项目根目录）：
 *   javac -encoding UTF-8 -cp build/compose/jars/ResonantFennec-windows-x64-1.8.0.jar -d out DemoPlugin.java
 *   jar --create --file demo-plugin.jar -C out . -C resources META-INF
 * 然后把 demo-plugin.jar 放进 <程序根目录>/plugins/（与 ResonantFennec.exe 同级），重启程序。
 * 设置 → 关于 → 插件 里会看到「演示插件 v1.0.0」。
 */
public final class DemoPlugin implements LmtfPlugin {

    @Override
    public String getId() {
        return "demo.halfvol";
    }

    @Override
    public String getName() {
        return "演示插件";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public String getDescription() {
        return "把 PCM 音量减半，用来验证插件链路";
    }

    @Override
    public void onLoad(PluginContext context) {
        context.log("hello from demo plugin, app=" + context.getAppVersion());
        context.registerAudioProcessor(new AudioProcessor() {
            @Override
            public String getName() {
                return "half-volume";
            }

            @Override
            public boolean open(int sampleRate, int channels, int bitsPerSample) {
                context.log("open rate=" + sampleRate + " ch=" + channels + " bits=" + bitsPerSample);
                return true;
            }

            @Override
            public void process(short[] pcm, int frames) {
                for (int i = 0; i < pcm.length; i++) {
                    pcm[i] = (short) (pcm[i] / 2);
                }
            }

            @Override
            public void close() {
            }
        });
    }
}

