#!/bin/bash

if [ $# -eq 0 ]; then
    echo "Invalid usage. Please specify path to the file configuration_mapping.json as first argument."
    exit 1
fi

echo "Creating temporary index"
curl -XPUT "http://localhost:9200/saveandrestore_configuration_tmp"  -H 'Content-Type: application/json' --data @$1
echo

echo "Copying data to temporary index"
curl -XPOST "http://localhost:9200/_reindex"  -H 'Content-Type: application/json' -d '{"source":{"index": "saveandrestore_configuration"}, "dest":{"index":"saveandrestore_configuration_tmp"}}'
echo

echo "Flushing data to temporary index"
curl -XPOST "http://localhost:9200/saveandrestore_configuration_tmp/_flush"
echo

echo "Delete original index"
curl -XDELETE "http://localhost:9200/saveandrestore_configuration"
echo

echo "Re-creating original index"
curl -XPUT "http://localhost:9200/saveandrestore_configuration"  -H 'Content-Type: application/json' --data @$1
echo

echo "Copying data to original index"
curl -XPOST "http://localhost:9200/_reindex"  -H 'Content-Type: application/json' -d '{"source":{"index": "saveandrestore_configuration_tmp"}, "dest":{"index":"saveandrestore_configuration"}}'
echo

echo "Flushing data to original index"
curl -XPOST "http://localhost:9200/saveandrestore_configuration/_flush"
echo

echo "Delete temporary index"
curl -XDELETE "http://localhost:9200/saveandrestore_configuration_tmp"
echo
