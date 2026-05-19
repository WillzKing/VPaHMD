import zmq
import os
import time
import json
from datetime import datetime

def run_server():
    context = zmq.Context()
    socket = context.socket(zmq.PULL)

    socket.bind("tcp://*:5558")

    log_file = "android_data.log"
    
    if os.path.exists(log_file):
        os.remove(log_file)
        
    packet_counter = 0

    print("--- ZMQ SERVER STARTED ---")
    print("Port: 5558 | Waiting for data from Android...")
    print()

    try:
        while True:
            try:
                message = socket.recv_string(zmq.NOBLOCK)
            except zmq.Again:
                time.sleep(0.1)
                continue

            packet_counter += 1
            current_time = time.strftime("%H:%M:%S")
            
            try:
                data = json.loads(message)

                telephony_info = data.get("telephony", [])
                location_data = data.get("location")
                network_data = data.get("networkUsage")

                log_entry = f"Packet #{packet_counter} | {current_time}\n"
                log_entry += "=" * 60 + "\n"

                if telephony_info:
                    log_entry += f"[TELEPHONY] Found {len(telephony_info)} cell(s)\n"
                    for i, cell in enumerate(telephony_info):
                        cell_type = cell.get("type", "UNKNOWN")
                        log_entry += f"  Cell {i+1}: {cell_type}\n"
                        if "identity" in cell:
                            log_entry += "    Identity:\n"
                            for key, value in cell["identity"].items():
                                log_entry += f"      - {key}: {value}\n"
                        if "signalStrength" in cell:
                            log_entry += "    Signal Strength:\n"
                            for key, value in cell["signalStrength"].items():
                                log_entry += f"      - {key}: {value}\n"

                if location_data:
                    log_entry += "[LOCATION] GPS Data:\n"
                    log_entry += f"  Latitude:  {location_data.get('latitude', 'N/A')}\n"
                    log_entry += f"  Longitude: {location_data.get('longitude', 'N/A')}\n"
                    log_entry += f"  Altitude:  {location_data.get('altitude', 'N/A')} m\n"
                    log_entry += f"  Accuracy:  {location_data.get('accuracy', 'N/A')} m\n"
                    log_entry += f"  Time:      {datetime.fromtimestamp(location_data.get('time', 0)/1000).strftime('%Y-%m-%d %H:%M:%S')}\n"

                if network_data:
                    log_entry += "[NETWORK] Traffic Data:\n"
                    log_entry += f"  Total Sent:      {network_data.get('totalBytesSent', 0)} bytes\n"
                    log_entry += f"  Total Received:  {network_data.get('totalBytesReceived', 0)} bytes\n"

                log_entry += "=" * 60 + "\n\n"

                with open(log_file, "a", encoding="utf-8") as f:
                    f.write(log_entry)

                print(f"[{current_time}] Packet #{packet_counter} received with {len(telephony_info)} cells")

            except json.JSONDecodeError:
                log_entry = f"Packet #{packet_counter} | {message} | {current_time}\n"
                with open(log_file, "a", encoding="utf-8") as f:
                    f.write(log_entry)
                print(f"[{current_time}] Raw message #{packet_counter}: {message[:50]}...")


    except KeyboardInterrupt:
        print("\nServer stopped by user.")

        if os.path.exists(log_file):
            print("\n--- FULL LOG ---")
            with open(log_file, "r", encoding="utf-8") as f:
                print(f.read())
    finally:
        socket.close()
        context.term()

if __name__ == "__main__":
    run_server()

