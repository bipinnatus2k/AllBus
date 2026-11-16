package io.lunascope.bus.network.bean;


import java.util.ArrayList;
import java.util.List;
import java.util.Date;

/**
 * Auto-generated: 2023-04-02 17:7:9
 *
 * @author json.cn (i@json.cn)
 * @website http://www.json.cn/java2pojo/
 */
public class RouteDetailsOfStation {

    private int RouteID;
    private ArrayList<RealtimeInfoList> RealtimeInfoList;
    private String StationID;
    private String StationName;
    private String RouteName;
    private String EndStaInfo;
    private Date FirstTime;
    private Date LastTime;
    private String FirtLastShiftInfo;
    private String FirtLastShiftInfo2;
    private String MainSubRouteID;
    private String RoutePrice;
    public void setRouteID(int RouteID) {
        this.RouteID = RouteID;
    }
    public int getRouteID() {
        return RouteID;
    }

    public void setRealtimeInfoList(ArrayList<RealtimeInfoList> RealtimeInfoList) {
        this.RealtimeInfoList = RealtimeInfoList;
    }
    public List<RealtimeInfoList> getRealtimeInfoList() {
        return RealtimeInfoList;
    }

    public void setStationID(String StationID) {
        this.StationID = StationID;
    }
    public String getStationID() {
        return StationID;
    }

    public void setStationName(String StationName) {
        this.StationName = StationName;
    }
    public String getStationName() {
        return StationName;
    }

    public void setRouteName(String RouteName) {
        this.RouteName = RouteName;
    }
    public String getRouteName() {
        return RouteName;
    }

    public void setEndStaInfo(String EndStaInfo) {
        this.EndStaInfo = EndStaInfo;
    }
    public String getEndStaInfo() {
        return EndStaInfo;
    }

    public void setFirstTime(Date FirstTime) {
        this.FirstTime = FirstTime;
    }
    public Date getFirstTime() {
        return FirstTime;
    }

    public void setLastTime(Date LastTime) {
        this.LastTime = LastTime;
    }
    public Date getLastTime() {
        return LastTime;
    }

    public void setFirtLastShiftInfo(String FirtLastShiftInfo) {
        this.FirtLastShiftInfo = FirtLastShiftInfo;
    }
    public String getFirtLastShiftInfo() {
        return FirtLastShiftInfo;
    }

    public void setFirtLastShiftInfo2(String FirtLastShiftInfo2) {
        this.FirtLastShiftInfo2 = FirtLastShiftInfo2;
    }
    public String getFirtLastShiftInfo2() {
        return FirtLastShiftInfo2;
    }

    public void setMainSubRouteID(String MainSubRouteID) {
        this.MainSubRouteID = MainSubRouteID;
    }
    public String getMainSubRouteID() {
        return MainSubRouteID;
    }

    public void setRoutePrice(String RoutePrice) {
        this.RoutePrice = RoutePrice;
    }
    public String getRoutePrice() {
        return RoutePrice;
    }

}
