import frb.axeron.manager.ai.OfflineInference;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public final class OfflineInferenceSmoke {
    public static void main(String[] args) throws IOException {
        byte[] model = Path.of(args[0]).toAbsolutePath().toString().getBytes(StandardCharsets.UTF_8);
        byte[] question = "What is 17 + 25? Reply with only the number.".getBytes(StandardCharsets.UTF_8);
        String answer = new String(OfflineInference.generate(model, question), StandardCharsets.UTF_8).trim();
        if (!answer.equals("42")) throw new AssertionError("Unexpected inference result: " + answer);
        try {
            OfflineInference.generate(model, new byte[4097]);
            throw new AssertionError("Oversized input accepted");
        } catch (IOException valid) {
            if (!valid.getMessage().equals("Offline input length is invalid")) throw valid;
        }
        try {
            OfflineInference.generate("/nonexistent/model.gguf".getBytes(StandardCharsets.UTF_8), question);
            throw new AssertionError("Missing model accepted");
        } catch (IOException valid) {
            if (!valid.getMessage().equals("Unable to load the offline model")) throw valid;
        }
        System.out.println("Qwen inference returned 42; oversized prompt and missing model rejected");
    }
}
