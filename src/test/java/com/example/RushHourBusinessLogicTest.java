package com.example;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exhaustive JUnit 5 test suite covering Two-Player Rush Hour business logic,
 * movement rules, win conditions, random machine opponent, level parsing, editor rules,
 * and local H2 SQL persistence.
 */
class RushHourBusinessLogicTest {

    private Board createCleanTestBoard() {
        HeroCar heroA = new HeroCar(
                "A", 2, Orientation.HORIZONTAL, 1, 1,
                HeroCar.Owner.HUMAN, 1, 5, HeroCar.ExitDirection.RIGHT
        );
        HeroCar heroB = new HeroCar(
                "B", 2, Orientation.HORIZONTAL, 3, 2,
                HeroCar.Owner.MACHINE, 3, 0, HeroCar.ExitDirection.LEFT
        );
        List<Vehicle> obstacles = List.of(
                new Vehicle("V1", 2, Orientation.VERTICAL, 0, 4),
                new Vehicle("V2", 3, Orientation.HORIZONTAL, 5, 0)
        );
        return new Board(6, 6, heroA, heroB, obstacles);
    }

    @Test
    void defaultBoardHasSixRowsAndTwelveColsAndTwoHeroCars() {
        Board board = new BoardConfigLoader().createDefaultBoard();
        assertEquals(6, board.getRows());
        assertEquals(12, board.getCols());
        assertNotNull(board.getHeroA());
        assertNotNull(board.getHeroB());
        assertEquals(HeroCar.Owner.HUMAN, board.getHeroA().getOwner());
        assertEquals(HeroCar.Owner.MACHINE, board.getHeroB().getOwner());
    }

    @Test
    void longSlideAlongFixedAxisSucceedsWhenPathIsClear() {
        Board board = createCleanTestBoard();
        // Hero A is at row 1, col 1..2; cols 3..5 on row 1 are empty -> can slide 3 steps right
        assertTrue(board.canSlide(board.getHeroA(), 3));
        assertTrue(board.slideVehicle("A", 3));
        assertEquals(4, board.getHeroA().getCol());
        assertTrue(board.hasWon(HeroCar.Owner.HUMAN));
    }

    @Test
    void vehicleCannotSlideOverAnotherVehicleOrOutOfBounds() {
        Board board = createCleanTestBoard();
        // V1 occupies (0,4) and (1,4); Hero A at (1,1) of length 2 cannot slide 3 right because col 4 is blocked at (1,4)
        assertFalse(board.canSlide(board.getHeroA(), 3));
        assertFalse(board.slideVehicle("A", 3));
        assertEquals(1, board.getHeroA().getCol());

        // Hero B at (3,2) can slide left by 2 to col 0, but not 3 (out of bounds on left)
        assertTrue(board.canSlide(board.getHeroB(), -2));
        assertFalse(board.canSlide(board.getHeroB(), -3));
        assertFalse(board.slideVehicle("B", -3));
    }

    @Test
    void zeroDeltaSlideIsRejected() {
        Board board = createCleanTestBoard();
        assertFalse(board.canSlide(board.getHeroA(), 0));
        assertFalse(board.slideVehicle("A", 0));
    }

    @Test
    void heroCarBWinConditionTriggersWhenExitingLeft() {
        Board board = createCleanTestBoard();
        assertTrue(board.slideVehicle("B", -2));
        assertEquals(0, board.getHeroB().getCol());
        assertTrue(board.slideVehicle("B", -1));
        assertTrue(board.hasWon(HeroCar.Owner.MACHINE));
    }

    @Test
    void editorAddsRemovesAndPlacesVehiclesSafely() {
        Board board = createCleanTestBoard();

        // Add valid obstacle in empty space (row 2, col 3..4)
        assertTrue(board.addObstacle(new Vehicle("X1", 2, Orientation.HORIZONTAL, 2, 3)));
        assertNotNull(board.findVehicleById("X1"));

        // Reject duplicate ID
        assertFalse(board.addObstacle(new Vehicle("X1", 2, Orientation.HORIZONTAL, 4, 0)));

        // Reject overlapping Hero B at (3,2)
        assertFalse(board.addObstacle(new Vehicle("BAD", 2, Orientation.HORIZONTAL, 3, 1)));

        // Place V1 to another valid vertical spot (row 2, col 5 -> occupies (2,5) and (3,5))
        assertTrue(board.placeVehicle("V1", 2, 5));
        assertEquals(2, board.findVehicleById("V1").getRow());
        assertEquals(5, board.findVehicleById("V1").getCol());

        // Cannot remove Hero Car A or B, can remove obstacle X1
        assertFalse(board.removeObstacle("A"));
        assertFalse(board.removeObstacle("B"));
        assertTrue(board.removeObstacle("X1"));
        assertNull(board.findVehicleById("X1"));
    }

    @Test
    void randomMoveStrategySelectsValidOneTurnSuccessor() {
        Board board = createCleanTestBoard();
        List<Board> allNext = board.generateNextStates();
        assertFalse(allNext.isEmpty());

        MoveStrategy strategy = new RandomMoveStrategy(new Random(42L));
        Board chosen = strategy.chooseNextState(board);
        assertNotNull(chosen);
        assertEquals(board.getRows(), chosen.getRows());
        assertEquals(board.getCols(), chosen.getCols());
    }

    @Test
    void boardConfigLoaderParsesTxtJsonXmlAndFallsBackOnInvalidPath() throws Exception {
        BoardConfigLoader loader = new BoardConfigLoader();

        // Missing path falls back to default 6x12 board
        Board fallback = loader.loadOrDefault("non_existent_level_file.txt");
        assertEquals(6, fallback.getRows());
        assertEquals(12, fallback.getCols());

        // .txt file
        Path txtFile = Files.createTempFile("rushhour-test-", ".txt");
        Files.writeString(txtFile, """
                SIZE 6 8
                HERO_A A 2 HORIZONTAL 1 0 1 7 RIGHT
                HERO_B B 2 HORIZONTAL 4 5 4 0 LEFT
                OBSTACLE O1 2 VERTICAL 0 3
                """);
        Board fromTxt = loader.loadOrDefault(txtFile.toString());
        assertEquals(6, fromTxt.getRows());
        assertEquals(8, fromTxt.getCols());
        assertNotNull(fromTxt.findVehicleById("O1"));
        Files.deleteIfExists(txtFile);

        // .json file
        Path jsonFile = Files.createTempFile("rushhour-test-", ".json");
        Files.writeString(jsonFile, """
                {
                  "rows": 6,
                  "cols": 10,
                  "heroA": { "id": "A", "length": 2, "orientation": "HORIZONTAL", "row": 1, "col": 1, "exitRow": 1, "exitCol": 9, "exitDirection": "RIGHT" },
                  "heroB": { "id": "B", "length": 2, "orientation": "HORIZONTAL", "row": 3, "col": 6, "exitRow": 3, "exitCol": 0, "exitDirection": "LEFT" },
                  "obstacles": [
                    { "id": "J1", "length": 2, "orientation": "VERTICAL", "row": 2, "col": 4 }
                  ]
                }
                """);
        Board fromJson = loader.loadOrDefault(jsonFile.toString());
        assertEquals(10, fromJson.getCols());
        assertNotNull(fromJson.findVehicleById("J1"));
        Files.deleteIfExists(jsonFile);

        // .xml file
        Path xmlFile = Files.createTempFile("rushhour-test-", ".xml");
        Files.writeString(xmlFile, """
                <board rows="6" cols="12">
                  <heroA id="A" length="2" orientation="HORIZONTAL" row="0" col="0" exitRow="0" exitCol="11" exitDirection="RIGHT" />
                  <heroB id="B" length="2" orientation="HORIZONTAL" row="5" col="8" exitRow="5" exitCol="0" exitDirection="LEFT" />
                  <obstacle id="X_OB" length="3" orientation="VERTICAL" row="1" col="5" />
                </board>
                """);
        Board fromXml = loader.loadOrDefault(xmlFile.toString());
        assertEquals(12, fromXml.getCols());
        assertNotNull(fromXml.findVehicleById("X_OB"));
        Files.deleteIfExists(xmlFile);
    }

    @Test
    void repositorySavesAndLoadsBoardInH2Database() throws SQLException {
        String url = "jdbc:h2:mem:rushhour_test_db;DB_CLOSE_DELAY=-1";
        BoardRepository repo = new BoardRepository(url, "sa", "");
        repo.initializeSchema();

        Board board = createCleanTestBoard();
        board.slideVehicle("A", 1);
        repo.saveBoard("junit_saved_board", board);

        List<String> names = repo.listSavedBoards();
        assertTrue(names.contains("junit_saved_board"));

        Board loaded = repo.loadBoard("junit_saved_board");
        assertNotNull(loaded);
        assertEquals(2, loaded.getHeroA().getCol());
        assertEquals(board.getRows(), loaded.getRows());
        assertEquals(board.getCols(), loaded.getCols());
    }
}