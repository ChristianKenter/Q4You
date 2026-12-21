package app.controllers.impl;

import app.controllers.IController;
import app.dao.VideoDAO;
import app.dto.VideoDTO;
import app.dto.OllamaDTO;
import app.entities.QuizVideoRenderer;
import app.service.KokoroService;
import app.service.OllamaService;
import app.service.ResourceService;
import io.javalin.http.Context;
import dk.bugelhartmann.UserDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.LinkedHashMap;

public class VideoController implements IController {

    private static final java.util.List<String> BACKGROUND_IMAGES =
        java.util.List.of("1.jpg", "2.jpg", "3.jpg", "4.jpg", "5.jpg", "6.jpg", "7.jpg", "8.jpg", "9.jpg", "10.jpg", "11.jpg", "12.jpg", "13.jpg", "14.jpg", "15.jpg", "16.jpg", "17.jpg", "18.jpg", "19.jpg", "20.jpg", "21.jpg", "22.jpg", "23.jpg", "24.jpg", "25.jpg", "26.jpg", "27.jpg", "28.jpg", "29.jpg", "30.jpg", "31.jpg");

    private static String lastBackground = "";

    private static synchronized String nextBackground() {
        java.util.List<String> choices =
            new java.util.ArrayList<>(BACKGROUND_IMAGES);

        if (choices.size() > 1) {
            choices.remove(lastBackground);
        }

        String selected = choices.get(
            java.util.concurrent.ThreadLocalRandom.current()
                .nextInt(choices.size())
        );

        lastBackground = selected;

        return selected;
    }

    private final VideoDAO videoDAO = new VideoDAO();
    private static final Logger logger = LoggerFactory.getLogger(VideoController.class);

    private String username(Context ctx) {
        UserDTO client = ctx.attribute("client");
        return client.getUsername();
    }

    private boolean guestGenerating = false;

    private synchronized boolean startGuestGeneration() {
        if (guestGenerating) return false;
        guestGenerating = true;
        return true;
    }

    private synchronized void finishGuestGeneration() {
        guestGenerating = false;
    }

    public void createPublic(Context ctx) throws Exception {
        if (!startGuestGeneration()) {
            ctx.status(429).json(Map.of("msg", "Another guest video is being generated. Try again shortly."));
            return;
        }

        try {
            generate(ctx, false);
        } finally {
            finishGuestGeneration();
        }
    }

    public void create(Context ctx) throws Exception {
        generate(ctx, true);
    }
    private final Map<String, Integer> generationProgress = new LinkedHashMap<>();

    private synchronized void updateProgress(String id, int completed) {
        if (id == null || id.length() != 36) return;
        if (!generationProgress.containsKey(id) && generationProgress.size() >= 100) {
            generationProgress.remove(generationProgress.keySet().iterator().next());
        }
        generationProgress.put(id, completed);
    }

    public synchronized void progress(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.json(Map.of("completed",
                generationProgress.getOrDefault(ctx.pathParam("id"), 0)));
    }

    private void generate(Context ctx, boolean authenticated) throws Exception {
        String progressId = ctx.formParam("requestId");
        updateProgress(progressId, 0);
        String category = ctx.formParam("category");
        if (category == null || category.isBlank() || category.trim().length() > 150) {
            ctx.status(400).json(Map.of("msg", "Enter a topic between 1 and 150 characters."));
            return;
        }
        category = category.trim();

        String prompt =
                "Generate exactly one factual multiple-choice quiz question about " + category + ".\n" +
                        "The question must be about " + category + ", not another subject.\n" +
                        "Write exactly four answer options labeled A., B., C., and D., each on its own line.\n" +
                        "All four options must belong to the category and be relevant to the question.\n" +
                        "Exactly one option must be correct. The other three must be incorrect.\n" +
                        "Determine which option is correct before writing the answer line.\n\n" +
                        "The output must contain only these parts, in this order:\n" +
                        "1. The question.\n" +
                        "2. Four answer options, one per line.\n" +
                        "3. One final answer line.\n\n" +
                        "The final answer line must contain the word Answer, the correct letter, " +
                        "three periods, a space, the exact text of the correct option, and three periods.\n" +
                        "Copy the correct option text exactly. Do not substitute another option.\n" +
                        "Do not repeat the answer, add explanations, or include any extra text.\n" +
                        "Do not include blank lines.";

        String step = "quiz generation (Ollama)";
        byte[] video;
        try {
            OllamaService ollamaService = new OllamaService();
            OllamaDTO ollamaResponse = ollamaService.ollamaAPI(prompt);

            if (ollamaResponse.getResponse() == null ||
                    !ollamaResponse.getResponse().contains("?") ||
                    !ollamaResponse.getResponse().contains("Answer")) {
                throw new IllegalStateException("Invalid quiz response");
            }

            updateProgress(progressId, 1);
            step = "voice generation (Kokoro)";
            KokoroService kokoroService = new KokoroService();
            byte[] kokoroResponseQuestion = kokoroService.kokoroAPI(ollamaResponse.getQuestion());
            byte[] kokoroResponseAnswer = kokoroService.kokoroAPI(ollamaResponse.getAnswer());

            updateProgress(progressId, 2);
            step = "loading images and sounds";
            ResourceService resourceService = new ResourceService();
            byte[] imageResponse = resourceService.imageAPI(nextBackground());
            updateProgress(progressId, 3);
            byte[] countDownResponse = resourceService.countdownAPI("countdown.wav");
            byte[] backgroundMusicResponse = resourceService.backgroundMusicAPI("backgroundmusic.wav");

            updateProgress(progressId, 4);
            step = "video rendering (FFmpeg)";
            video = QuizVideoRenderer.render(
                    imageResponse,
                    kokoroResponseQuestion,
                    countDownResponse,
                    kokoroResponseAnswer,
                    backgroundMusicResponse,
                    ollamaResponse
            );
            if (video.length < 12 || video[4] != 'f' || video[5] != 't' ||
                    video[6] != 'y' || video[7] != 'p') {
                throw new IllegalStateException("Renderer did not return an MP4");
            }
        } catch (Exception e) {
            logger.error("Video generation failed during " + step, e);
            ctx.status(502).json(Map.of("msg", "Video generation failed during " + step + ". Check the backend service."));
            return;
        }
        if (authenticated) {
            int id = videoDAO.createDraft(username(ctx), category, video);
            ctx.header("X-Video-Id", String.valueOf(id));
        } else {
            String token = videoDAO.createGuestDraft(category, video);
            if (token != null) ctx.header("X-Guest-Draft", token);
        }
        ctx.header("Cache-Control", "no-store");
        ctx.contentType("video/mp4");
        ctx.result(video);
        updateProgress(progressId, 5);
    }

    public void saveGuest(Context ctx) {
        String token = ctx.formParam("draft");
        if (token == null || token.isBlank()) {
            ctx.status(400).json(Map.of("msg", "Guest preview is missing."));
            return;
        }

        VideoDTO video = videoDAO.saveGuestDraft(username(ctx), token);
        if (video == null) {
            ctx.status(404).json(Map.of("msg", "This guest preview expired. Generate a new video to save it."));
            return;
        }
        ctx.json(video);
    }

    public void read(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        ctx.json(videoDAO.findSaved(username(ctx)));
    }

    public void save(Context ctx) {
        VideoDTO video = videoDAO.save(username(ctx), ctx.pathParamAsClass("id", Integer.class).get());
        if (video == null) {
            ctx.status(404).json(Map.of("msg", "Video not found."));
            return;
        }
        ctx.json(video);
    }

    public void content(Context ctx) {
        byte[] mp4 = videoDAO.readMp4(username(ctx), ctx.pathParamAsClass("id", Integer.class).get());
        if (mp4 == null) {
            ctx.status(404).json(Map.of("msg", "Saved video not found."));
            return;
        }
        ctx.header("Cache-Control", "no-store");
        ctx.contentType("video/mp4");
        ctx.result(mp4);
    }

    public void update(Context ctx) {
        String title = ctx.formParam("title");
        if (title == null || title.isBlank() || title.trim().length() > 150) {
            ctx.status(400).json(Map.of("msg", "Enter a title between 1 and 150 characters."));
            return;
        }
        VideoDTO video = videoDAO.update(username(ctx), ctx.pathParamAsClass("id", Integer.class).get(), title.trim());
        if (video == null) {
            ctx.status(404).json(Map.of("msg", "Saved video not found."));
            return;
        }
        ctx.json(video);
    }

    public void delete(Context ctx) {
        if (!videoDAO.delete(username(ctx), ctx.pathParamAsClass("id", Integer.class).get())) {
            ctx.status(404).json(Map.of("msg", "Saved video not found."));
            return;
        }
        ctx.status(204);
    }
}
