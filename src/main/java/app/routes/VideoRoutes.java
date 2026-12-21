package app.routes;

import app.controllers.impl.VideoController;
import app.security.Roles;
import io.javalin.apibuilder.EndpointGroup;

import static io.javalin.apibuilder.ApiBuilder.*;

public class VideoRoutes {
    private final VideoController videoController = new VideoController();

    protected EndpointGroup getRoutes() {
        return () -> {
            post("/generate-video", videoController::create, Roles.STANDARD);
            post("/generate-public", videoController::createPublic, Roles.ANYONE);
            get("/progress/{id}", videoController::progress, Roles.ANYONE);
            post("/save-guest", videoController::saveGuest, Roles.STANDARD);
            get("/saved", videoController::read, Roles.STANDARD);
            put("/save/{id}", videoController::save, Roles.STANDARD);
            get("/saved/{id}/content", videoController::content, Roles.STANDARD);
            put("/saved/{id}", videoController::update, Roles.STANDARD);
            delete("/saved/{id}", videoController::delete, Roles.STANDARD);
        };
    }
}
