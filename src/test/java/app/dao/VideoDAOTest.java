package app.dao;

import app.config.HibernateConfig;
import app.dto.VideoDTO;
import app.entities.Client;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class VideoDAOTest {
    private final ClientDAO clientDAO = new ClientDAO();
    private final VideoDAO videoDAO = new VideoDAO();
    private String owner;
    private String other;

    @BeforeEach
    void setUp() {
        owner = "test" + UUID.randomUUID().toString().substring(0, 8);
        other = "test" + UUID.randomUUID().toString().substring(0, 8);
        clientDAO.createClient(owner, "TestPassword123");
        clientDAO.createClient(other, "TestPassword123");
    }

    @AfterEach
    void cleanUp() {
        EntityManager em = HibernateConfig.getEntityManagerFactory().createEntityManager();
        try {
            em.getTransaction().begin();
            em.createQuery("SELECT c FROM Client c WHERE c.clientName IN :names", Client.class)
                    .setParameter("names", java.util.List.of(owner, other)).getResultList()
                    .forEach(client -> {
                        em.createQuery("DELETE FROM Video v WHERE v.createdBy = :client")
                                .setParameter("client", client).executeUpdate();
                        em.remove(client);
                    });
            em.getTransaction().commit();
        } finally {
            if (em.getTransaction().isActive()) em.getTransaction().rollback();
            em.close();
        }
    }

    @Test
    void shouldSaveReadRenameAndRemoveOnlyOwnVideo() {
        byte[] mp4 = new byte[] {1, 2, 3, 4};
        int id = videoDAO.createDraft(owner, "Geography", mp4);
        assertTrue(videoDAO.findSaved(owner).isEmpty());
        assertNull(videoDAO.readMp4(owner, id));
        assertNull(videoDAO.save(other, id));

        VideoDTO saved = videoDAO.save(owner, id);
        assertEquals(id, saved.getVideoId());
        assertEquals("Geography", saved.getTopic());
        assertEquals(1, videoDAO.findSaved(owner).size());
        assertTrue(videoDAO.findSaved(other).isEmpty());
        assertArrayEquals(mp4, videoDAO.readMp4(owner, id));
        assertNull(videoDAO.readMp4(other, id));
        assertNull(videoDAO.update(other, id, "Wrong account"));
        assertFalse(videoDAO.delete(other, id));

        assertEquals("New title", videoDAO.update(owner, id, "New title").getTitle());
        videoDAO.createDraft(owner, "History", mp4);
        assertEquals(1, videoDAO.findSaved(owner).size());
        assertTrue(videoDAO.delete(owner, id));
        assertTrue(videoDAO.findSaved(owner).isEmpty());
    }

    @Test
    void shouldReplaceOnlyUnsavedDraft() {
        int first = videoDAO.createDraft(owner, "Football", new byte[] {1});
        int next = videoDAO.createDraft(owner, "Music", new byte[] {2});
        assertNull(videoDAO.save(owner, first));
        assertNotNull(videoDAO.save(owner, next));
    }
}
