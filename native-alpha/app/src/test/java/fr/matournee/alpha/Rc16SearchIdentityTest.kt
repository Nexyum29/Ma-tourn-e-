package fr.matournee.alpha

import org.junit.Assert.*
import org.junit.Test

class Rc16SearchIdentityTest {
    // Representative positions, not live business-coordinate verification.
    private val point=GeoPoint(48.667,-3.913)
    private val brand=Candidate(point,"CocciMarket, 2 Rue Albert Louppe, 29660 Carantec",true,false,"CocciMarket")
    private val other=Candidate(GeoPoint(48.45,-3.89),"CocciMarket, 3 Rue Jules Ferry, 29410 Plounéour-Ménez",true,false,"CocciMarket")
    private val recent=Candidate(point.copy(latitude=48.6671),"CHEZ MATHIEU - COCCIMARKET, 2 RUE ALBERT LOUPPE 29660 CARANTEC",localLabel="Récent")
    private val relay=Candidate(point.copy(latitude=48.6672),"Pickup Station Relais Pickup Coccimarket CHEZ Mathieu, 4 Rue Albert Louppe, 29660 Carantec",true,false,"Pickup Station Relais Pickup Coccimarket CHEZ Mathieu")
    private val osm=Candidate(point.copy(latitude=48.66705),"Chez Mathieu, 2 Rue Albert Louppe, 29660 Carantec",true,false,"Chez Mathieu","OpenStreetMap")
    @Test fun screenshotFourBusinessAliasesCollapseRegardlessOfProviderOrder(){
        val rows=listOf(brand,other,recent,relay,osm)
        for(i in rows.indices){
            val result=SearchRank.deduplicate("coccim",rows.drop(i)+rows.take(i),point)
            assertEquals(2,result.size)
            val carantec=result.single{it.name.contains("Carantec",true)}
            assertEquals(brand.name,carantec.name)
            assertEquals("Récent",carantec.localLabel)
            assertTrue(carantec.isPro&&carantec.osmSource)
            assertTrue(SearchRank.professionMatches("mathieu carantec",carantec))
            assertEquals(other.name,result.single{it.name.contains("Plounéour",true)}.name)
        }
    }
    @Test fun progressiveMergingKeepsTradingAliasesAndAttribution(){
        val first=SearchRank.deduplicate("coccim",listOf(recent,osm),point)
        val second=SearchRank.deduplicate("coccim",first+brand+relay+other,point)
        assertEquals(2,second.size)
        val match=second.first{it.name.contains("Carantec",true)}
        assertTrue(match.osmSource&&match.isPro)
        assertTrue(SearchRank.professionMatches("coccim",match))
        assertTrue(SearchRank.professionMatches("mathieu",match))
        val repeated=SearchRank.deduplicate("coccim",second+second,point)
        assertEquals(second.size,repeated.size)
        assertEquals(match.searchAliases.split(' ').toSet(),repeated.first{it.name.contains("Carantec",true)}.searchAliases.split(' ').toSet())
    }
    @Test fun preserveSeparateStoresAndPlainAddressesEvenWhenCoordinatesMatch(){
        val sameStreet=brand.copy(name="CocciMarket, 4 Rue Albert Louppe, 29660 Carantec")
        val unrelated=Candidate(point,"Pharmacie Albert Louppe, 2 Rue Albert Louppe, 29660 Carantec",true,false,"Pharmacie Albert Louppe",searchAliases="coccimarket pharmacie")
        val plain=Candidate(point,"2 Rue Albert Louppe 29660 Carantec")
        val differentTown=brand.copy(name="CocciMarket, 2 Rue Albert Louppe, 29600 Morlaix")
        assertEquals(5,SearchRank.deduplicate("coccim",listOf(brand,sameStreet,unrelated,plain,differentTown),point).size)
        // The relay cannot bridge the formerly distinct buildings.
        assertEquals(2,SearchRank.deduplicate("coccim",listOf(brand,sameStreet,relay),point).size)
    }
    @Test fun savedEntranceWinsAndStandaloneRelayRemainsSearchable(){
        val entrance=recent.copy(point=point.copy(latitude=48.6673),localLabel="Entrée mémorisée")
        val result=SearchRank.deduplicate("coccim",listOf(brand,entrance,osm,relay),point).single()
        assertEquals(entrance.point,result.point)
        assertEquals("Entrée mémorisée",result.localLabel)
        assertEquals(relay.name,SearchRank.deduplicate("pickup",listOf(relay),point).single().name)
    }
}
