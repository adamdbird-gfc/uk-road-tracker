package com.roadprints.capture;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class VehicleDepartureTest {
    private List<FootTraceValidator.Sample> trace(double slow) {
        List<FootTraceValidator.Sample> rows=new ArrayList<>();
        double[] speeds={1,0,0,slow,slow,slow,slow,8};
        for(int i=0;i<speeds.length;i++)
            rows.add(new FootTraceValidator.Sample(0,51+Math.max(0,i-2)*.00032,5,100000L+i*10000L,speeds[i],i));
        return rows;
    }
    @Test public void backtrackOnlyConfirmedExit(){
        assertEquals(2,VehicleDeparture.parked(trace(3.5),140000,7));
        assertEquals(-1,VehicleDeparture.parked(trace(1.3),140000,7));
        assertEquals(-1,VehicleDeparture.parked(trace(3.5),0,7));
        assertEquals(-1,VehicleDeparture.parked(trace(3.5),140000,6));
        assertEquals(-1,VehicleDeparture.parked(trace(3.5),180000,7));
    }
}
