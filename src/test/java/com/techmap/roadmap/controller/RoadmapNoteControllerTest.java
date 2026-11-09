package com.techmap.roadmap.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.techmap.roadmap.dto.response.roadmapnote.RoadmapNoteResponse;
import com.techmap.roadmap.service.IRoadmapNoteService;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Notes are personal: nobody, including the roadmap owner or an editor, can list other users' notes. */
class RoadmapNoteControllerTest {
  private final IRoadmapNoteService service = mock(IRoadmapNoteService.class);
  private final org.springframework.test.web.servlet.MockMvc mvc =
      MockMvcBuilders.standaloneSetup(new RoadmapNoteController(service)).build();

  @Test
  void listingAllNotesOnARoadmapIsNotAvailableAndNeverReachesTheService() throws Exception {
    mvc.perform(get("/api/roadmap/roadmap-1/notes/all")).andExpect(status().is4xxClientError());
    mvc.perform(get("/api/roadmap/roadmap-1/notes/all").param("page", "1").param("size", "50"))
        .andExpect(status().is4xxClientError());
    verifyNoInteractions(service);
  }

  @Test
  void aUserStillReadsTheirOwnNote() throws Exception {
    when(service.getNoteByRoadmapAndUser("roadmap-1")).thenReturn(RoadmapNoteResponse.builder().build());
    mvc.perform(get("/api/roadmap/roadmap-1/notes")).andExpect(status().isOk());
    verify(service).getNoteByRoadmapAndUser("roadmap-1");
  }
}
