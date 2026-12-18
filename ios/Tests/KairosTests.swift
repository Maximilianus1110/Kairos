import XCTest
@testable import Kairos

final class KairosTests: XCTestCase {
    let title = Title(tmdb:42,series:false,name:"Dune: Part Two",original:"Dune: Part Two",year:"2024")

    func testMediaIdentityAndProgress() {
        var state = CollectionState()
        var item = Record(title:title,position:0.5,duration:100)
        XCTAssertFalse(item.resume)
        item.position = 78
        XCTAssertTrue(item.resume)
        state.update(item)
        item.position = 80
        XCTAssertTrue(item.seen)
        XCTAssertFalse(item.resume)
        state.update(item)
        item.updated = .distantPast
        item.position = 4
        state.update(item)
        XCTAssertEqual(state.history.first?.position,80)
        let show = Title(tmdb:42,series:true,name:"Serie")
        for number in 1...2 {
            state.update(Record(title:show,episode:Episode(season:1,number:number),position:30,duration:120))
        }
        XCTAssertEqual(state.history.count,3)
    }
    func testMatching() {
        XCTAssertEqual(Provider.allCases.count,13)
        XCTAssertTrue(Provider.netzkino.match(title,"Dune 2",year:"2024"))
        XCTAssertFalse(Provider.netzkino.match(title,"Dune 2",year:"1990"))
        XCTAssertFalse(Provider.serienstream.supports(false))
        XCTAssertFalse(Provider.archive.supports(true))
        let a = Source(url:URL(string:"https://cdn.example.com/1.mp4")!,provider:"A",label:"English")
        let b = Source(url:URL(string:"https://cdn.example.com/2.m3u8")!,provider:"B",label:"Deutsch")
        XCTAssertEqual(Source.ranked([a,b,a]),[b,a])
    }
    func testTVValidation() {
        XCTAssertEqual(LAN.setup("http://192.168.0.4:4200/s/abcd?manual=1")?.path,"/s/abcd/api")
        for invalid in ["http://10.1.1.999:4200/s/abcd","http://192.168.0.1:42/s/abcd","http://example.org:4200/s/abcd","http://10.0.0.4:4020/x"] {
            XCTAssertNil(LAN.setup(invalid))
        }
    }
    func testLinksAndCatalog() throws {
        for bad in ["http://insecure.example/a","https://127.0.0.1/video","https://test.local/","https://user:pass@example.org","file:///etc"] {
            XCTAssertNil(PublicWeb.link(bad))
        }
        XCTAssertTrue(Provider.playable(try XCTUnwrap(PublicWeb.link("https://cdn.example.org/file.m3u8?x=5"))))
        let row = try JSON.parse(Data(#"{"id":42,"media_type":"tv","name":"Serie","first_air_date":"2020-03-19","genre_ids":[16]}"#.utf8))
        let tv = try XCTUnwrap(Title.read(row,series:false))
        XCTAssertEqual(tv.year,"2020")
        XCTAssertEqual(tv.id,"tv/42")
        XCTAssertEqual(tv.genres,[16])
        XCTAssertNil(Title.read(JSON(["id":42,"media_type":"person","name":"Ada"]),series:false))
    }
}
