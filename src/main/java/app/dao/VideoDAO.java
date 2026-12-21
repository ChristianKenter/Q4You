package app.dao;

import app.config.HibernateConfig;
import app.dto.VideoDTO;
import app.entities.Client;
import app.entities.Video;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.time.LocalDateTime;

public class VideoDAO {
    private final EntityManagerFactory emf = HibernateConfig.getEntityManagerFactory();
    private final Map<String, Video> guestDrafts = new LinkedHashMap<>();
    private static final long MAX_GUEST_BYTES = 64L * 1024 * 1024;

    private void removeExpiredGuests() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(15);
        guestDrafts.entrySet().removeIf(entry ->
                entry.getValue().getCreatedAt().isBefore(cutoff));
    }

    public synchronized String createGuestDraft(String topic, byte[] mp4) {
        removeExpiredGuests();
        if (mp4.length > MAX_GUEST_BYTES) return null;

        while (guestDrafts.size() >= 10 ||
                guestDrafts.values().stream().mapToLong(v -> v.getMp4().length).sum()
                        + mp4.length > MAX_GUEST_BYTES) {
            guestDrafts.remove(guestDrafts.keySet().iterator().next());
        }

        Video video = new Video(topic, null);
        video.setMp4(mp4);
        String token = UUID.randomUUID().toString();
        guestDrafts.put(token, video);
        return token;
    }

    public synchronized VideoDTO saveGuestDraft(String clientName, String token) {
        removeExpiredGuests();
        Video draft = guestDrafts.get(token);
        if (draft == null) return null;

        VideoDTO saved = createVideo(clientName, draft.getTopic(), draft.getMp4(), true);
        guestDrafts.remove(token);
        return saved;
    }

    public int createDraft(String clientName, String topic, byte[] mp4) {
        return createVideo(clientName, topic, mp4, false).getVideoId();
    }

    private VideoDTO createVideo(String clientName, String topic, byte[] mp4, boolean saved) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            Client client = em.createQuery("SELECT c FROM Client c WHERE c.clientName = :name", Client.class)
                    .setParameter("name", clientName).getSingleResult();
            if (!saved) {
                em.createQuery("DELETE FROM Video v WHERE v.createdBy = :client AND v.saved = false")
                        .setParameter("client", client).executeUpdate();
            }
            Video video = new Video(topic, client);
            video.setMp4(mp4);
            video.setSaved(saved);
            em.persist(video);
            em.getTransaction().commit();
            return toDTO(video);
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }

    public List<VideoDTO> findSaved(String clientName) {
        EntityManager em = emf.createEntityManager();
        try {
            return em.createQuery(
                    "SELECT new app.dto.VideoDTO(v.videoId, v.topic, v.title, v.createdAt) " +
                    "FROM Video v WHERE v.createdBy.clientName = :name AND v.saved = true " +
                    "AND v.mp4 IS NOT NULL ORDER BY v.createdAt DESC, v.videoId DESC", VideoDTO.class)
                    .setParameter("name", clientName).getResultList();
        } finally {
            em.close();
        }
    }

    private Video findOwned(EntityManager em, String clientName, int id) {
        return em.createQuery(
                "SELECT v FROM Video v WHERE v.videoId = :id AND v.createdBy.clientName = :name " +
                "AND v.mp4 IS NOT NULL", Video.class)
                .setParameter("id", id).setParameter("name", clientName).getSingleResultOrNull();
    }

    private VideoDTO toDTO(Video video) {
        return new VideoDTO(video.getVideoId(), video.getTopic(), video.getTitle(), video.getCreatedAt());
    }

    public VideoDTO save(String clientName, int id) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            Video video = findOwned(em, clientName, id);
            if (video == null) return null;
            video.setSaved(true);
            em.getTransaction().commit();
            return toDTO(video);
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }

    public byte[] readMp4(String clientName, int id) {
        EntityManager em = emf.createEntityManager();
        try {
            Video video = findOwned(em, clientName, id);
            if (video == null || !Boolean.TRUE.equals(video.getSaved())) return null;
            return video.getMp4();
        } finally {
            em.close();
        }
    }

    public VideoDTO update(String clientName, int id, String title) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            Video video = findOwned(em, clientName, id);
            if (video == null || !Boolean.TRUE.equals(video.getSaved())) return null;
            video.setTitle(title);
            em.getTransaction().commit();
            return toDTO(video);
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }

    public boolean delete(String clientName, int id) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            Video video = findOwned(em, clientName, id);
            if (video == null || !Boolean.TRUE.equals(video.getSaved())) return false;
            em.remove(video);
            em.getTransaction().commit();
            return true;
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }
}
